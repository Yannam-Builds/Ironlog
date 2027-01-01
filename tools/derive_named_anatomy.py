"""Derive source-identified 2D masks; never modify the legacy body map.

Requires numpy, Pillow, numba, scipy and scikit-image. See the anatomy audit for
source acquisition. Surface means the nearest selected muscle in a skin-removed
exposure set, not a claim that this subset contains every anatomical occluder.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import importlib.metadata
import json
import os
import platform
import re
import zipfile
from pathlib import Path

os.environ.setdefault("NUMBA_CACHE_DIR", str(Path(__file__).resolve().parents[1] / "artifacts/anatomy-derived-20261018/.numba-cache"))

import numpy as np
from numba import njit
from PIL import Image, ImageDraw
from skimage.draw import polygon
from skimage.measure import find_contours

ARCHIVE_SHA = "40665852c49f218326590e204db91064a1ecfc3c6f8cbd7bbbcaac62c7cd409e"
BASE = "https://dbarchive.biosciencedbc.jp/data/bodyparts3d/20130619/"
CREDIT = "BodyParts3D, © The Database Center for Life Science licensed under CC Attribution 4.0 International"


def identity(name):
    """Match named source structures, never assign anatomy from polygon order."""
    if "right" not in name and "left" not in name:
        return None
    rules = [
        ("long head of", "biceps brachii", "bicepsLong", "bicepsLong", "biceps", True),
        ("short head of", "biceps brachii", "bicepsShort", "bicepsShort", "biceps", True),
        ("long head of", "triceps brachii", "tricepsLong", "tricepsLong", "triceps", True),
        ("lateral head of", "triceps brachii", "tricepsLateral", "tricepsLateral", "triceps", True),
        ("medial head of", "triceps brachii", "tricepsMedial", "tricepsMedial", "triceps", True),
        ("clavicular part", "deltoid", "frontDelts", "frontDelts", "shoulders", True),
        ("acromial part", "deltoid", "sideDelts", "sideDelts", "shoulders", True),
        ("spinal part", "deltoid", "rearDelts", "rearDelts", "shoulders", True),
        ("clavicular part", "pectoralis major", "upperChest", "upperChest", "chest", True),
        ("sternocostal part", "pectoralis major", "midChest", "midChest", "chest", True),
        ("abdominal part", "pectoralis major", "lowerChest", "lowerChest", "chest", True),
        ("long head of", "biceps femoris", "bicepsFemorisLong", None, "hamstrings", True),
        ("short head of", "biceps femoris", "bicepsFemorisShort", None, "hamstrings", True),
        ("medial head of", "gastrocnemius", "gastrocnemiusMedial", None, "calves", True),
        ("lateral head of", "gastrocnemius", "gastrocnemiusLateral", None, "calves", True),
    ]
    for first, second, key, evidence, parent, detail in rules:
        if first in name and second in name:
            return key, evidence, parent, detail
    simple = {
        "brachialis": ("brachialis", "brachialis", "arms", True),
        "rectus femoris": ("rectusFemoris", None, "quads", True),
        "vastus lateralis": ("vastusLateralis", None, "quads", True),
        "vastus medialis": ("vastusMedialis", None, "quads", True),
        "vastus intermedius": ("vastusIntermedius", None, "quads", True),
        "semitendinosus": ("semitendinosus", None, "hamstrings", True),
        "semimembranosus": ("semimembranosus", None, "hamstrings", True),
        "soleus": ("soleus", None, "calves", True),
        "gluteus maximus": ("gluteusMaximus", None, "glutes", True),
        "gluteus medius": ("gluteusMedius", None, "abductors", True),
        "gluteus minimus": ("gluteusMinimus", None, "abductors", True),
        "adductor longus": ("adductorLongus", None, "adductors", True),
        "adductor brevis": ("adductorBrevis", None, "adductors", True),
        "adductor magnus": ("adductorMagnus", None, "adductors", True),
        "adductor minimus": ("adductorMinimus", None, "adductors", True),
        "external oblique": ("obliques", "obliques", "core", False),
        "rhomboid major": ("rhomboidMajor", None, "upperBack", False),
        "rhomboid minor": ("rhomboidMinor", None, "upperBack", False),
        "serratus anterior": ("serratusAnterior", None, "chest", False),
        "sartorius": ("sartorius", None, "legs", False),
        "gracilis": ("gracilis", None, "adductors", False),
        "tensor fasciae latae": ("tensorFasciaeLatae", None, "abductors", False),
        "tibialis anterior": ("tibialisAnterior", None, "legs", False),
        "tibialis posterior": ("tibialisPosterior", None, "legs", False),
        "sternocleidomastoid": ("sternocleidomastoid", None, "neck", False),
    }
    stripped = name.replace("right ", "").replace("left ", "")
    if stripped in simple:
        return simple[stripped]
    if "trapezius" in name and "part of" in name:
        return "traps", "traps", "back", False
    if any(term in name for term in ("iliocostalis", "longissimus", "spinalis thoracis")):
        return "spinalErectors", "spinalErectors", "back", False
    if any(term in name for term in ("flexor carpi", "extensor carpi", "brachioradialis")):
        return "forearms", "forearms", "arms", False
    return None


def read_metadata(source):
    representations = {}
    with (source / "isa_parts_list_e.txt").open(encoding="utf-8-sig") as stream:
        for row in csv.reader(stream, delimiter="\t"):
            if len(row) >= 3:
                representations[row[0]] = row[1]
    concepts = {}
    with (source / "isa_element_parts.txt").open(encoding="utf-8-sig") as stream:
        for row in csv.reader(stream, delimiter="\t"):
            if len(row) >= 3 and row[0].startswith("FMA"):
                record = concepts.setdefault(row[0], {"conceptId": row[0], "sourceName": row[1], "elements": []})
                record["elements"].extend(row[2:])
    selected = []
    for concept in concepts.values():
        match = identity(concept["sourceName"])
        if match is None:
            continue
        key, evidence, parent, detail = match
        concept.update(muscleKey=key, evidenceKey=evidence, parentKey=parent, detail=detail,
                       anatomicalSide="right" if "right" in concept["sourceName"] else "left",
                       representationId=representations.get(concept["conceptId"]))
        selected.append(concept)
    # Multiple concept IDs may identify the same element. Never paint it twice.
    assignments = {}
    for concept in sorted(selected, key=lambda item: item["conceptId"]):
        for element in concept["elements"]:
            if element in assignments:
                old = assignments[element]
                if old["muscleKey"] != concept["muscleKey"]:
                    raise ValueError(f"Conflicting identity for {element}: {old} / {concept}")
                old["additionalConceptIds"].append(concept["conceptId"])
            else:
                assignments[element] = {**concept, "elementId": element, "additionalConceptIds": []}
    return [assignments[key] for key in sorted(assignments)]


def read_obj(data):
    vertices, triangles = [], []
    for line in data.decode("utf-8").splitlines():
        if line.startswith("v "):
            vertices.append([float(value) for value in line.split()[1:4]])
        elif line.startswith("f "):
            face = [int(value.split("/")[0]) for value in line.split()[1:]]
            face = [index - 1 if index > 0 else len(vertices) + index for index in face]
            for index in range(1, len(face) - 1):
                triangles.append([face[0], face[index], face[index + 1]])
    return np.asarray(vertices, dtype=np.float64), np.asarray(triangles, dtype=np.int32)


@njit(cache=True)
def rasterize(vertices, triangles, label, labels, depth):
    height, width = labels.shape
    for triangle in triangles:
        p0, p1, p2 = vertices[triangle[0]], vertices[triangle[1]], vertices[triangle[2]]
        area = (p1[1] - p2[1]) * (p0[0] - p2[0]) + (p2[0] - p1[0]) * (p0[1] - p2[1])
        if abs(area) < 1e-12:
            continue
        xmin = max(0, int(np.floor(min(p0[0], p1[0], p2[0]))))
        xmax = min(width - 1, int(np.ceil(max(p0[0], p1[0], p2[0]))))
        ymin = max(0, int(np.floor(min(p0[1], p1[1], p2[1]))))
        ymax = min(height - 1, int(np.ceil(max(p0[1], p1[1], p2[1]))))
        for y in range(ymin, ymax + 1):
            for x in range(xmin, xmax + 1):
                sx, sy = x + 0.5, y + 0.5
                a = ((p1[1] - p2[1]) * (sx - p2[0]) + (p2[0] - p1[0]) * (sy - p2[1])) / area
                b = ((p2[1] - p0[1]) * (sx - p2[0]) + (p0[0] - p2[0]) * (sy - p2[1])) / area
                c = 1.0 - a - b
                if a >= -1e-9 and b >= -1e-9 and c >= -1e-9:
                    z = a * p0[2] + b * p1[2] + c * p2[2]
                    if z < depth[y, x] - 1e-9 or (abs(z - depth[y, x]) <= 1e-9 and label < labels[y, x]):
                        depth[y, x] = z
                        labels[y, x] = label


def contour_path(mask):
    contours = find_contours(np.pad(mask.astype(np.uint8), 1), 0.5, fully_connected="low")
    paths, point_count, roundtrip = [], 0, np.zeros_like(mask, dtype=bool)
    for contour in contours:
        # find_contours uses sample centers; our viewBox uses pixel edges.
        points = contour[:, ::-1] - 0.5
        if np.allclose(points[0], points[-1]):
            points = points[:-1]
        direction = np.roll(points, -1, axis=0) - points
        previous = np.roll(direction, 1, axis=0)
        cross = previous[:, 0] * direction[:, 1] - previous[:, 1] * direction[:, 0]
        points = points[np.abs(cross) > 1e-12]
        if len(points) < 3:
            continue
        rr, cc = polygon(points[:, 1] - 0.5, points[:, 0] - 0.5, shape=mask.shape)
        roundtrip[rr, cc] ^= True  # even-odd fill preserves holes.
        paths.append("M" + "L".join(f"{x:g},{y:g}" for x, y in points) + "Z")
        point_count += len(points)
    mismatch = int(np.count_nonzero(roundtrip != mask))
    if mismatch:
        raise ValueError(f"Contour raster roundtrip changed {mismatch} pixel centers")
    ys, xs = np.nonzero(mask)
    bounds = [int(xs.min()), int(ys.min()), int(xs.max() + 1), int(ys.max() + 1)] if len(xs) else None
    return {"path": "".join(paths), "fillRule": "evenOdd", "pixelCount": int(mask.sum()),
            "bounds": bounds, "contourCount": len(paths), "pointCount": point_count,
            "roundtripMismatchPixels": mismatch}


def color(label):
    if not label:
        return 18, 23, 29
    # Stable distinct colors are source identity diagnostics, never recovery scores.
    import colorsys
    return tuple(int(value * 255) for value in colorsys.hsv_to_rgb((label * 0.61803398875) % 1, 0.54, 0.91))


def validate_primitives():
    """Independent fixtures catch reversed depth and lost holes before source work."""
    triangles = np.array([[0, 1, 2]], dtype=np.int32)
    near = np.array([[1., 1., 2.], [7., 1., 2.], [1., 7., 2.]])
    far = near.copy()
    far[:, 2] = 5
    for ordering in (((far, 2), (near, 1)), ((near, 1), (far, 2))):
        labels, depth = np.zeros((9, 9), dtype=np.uint16), np.full((9, 9), np.inf)
        for vertices, label in ordering:
            rasterize(vertices, triangles, label, labels, depth)
        if labels[2, 2] != 1:
            raise ValueError("Depth fixture failed: nearest structure not selected")
    donut = np.ones((11, 11), dtype=bool)
    donut[3:8, 3:8] = False
    result = contour_path(donut)
    if result["contourCount"] != 2:
        raise ValueError("Hole fixture failed")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", type=Path, default=Path("artifacts/anatomy-source-20261018"))
    parser.add_argument("--output-dir", type=Path, default=Path("app/src/main/assets/ironlog/anatomy"))
    parser.add_argument("--artifacts-dir", type=Path, default=Path("artifacts/anatomy-derived-20261018"))
    parser.add_argument("--width", type=int, default=768)
    parser.add_argument("--height", type=int, default=1536)
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    args.artifacts_dir.mkdir(parents=True, exist_ok=True)
    (args.artifacts_dir / "isolated").mkdir(exist_ok=True)
    validate_primitives()
    archive_path = args.source_dir / "isa_BP3D_4.0_obj_99.zip"
    with archive_path.open("rb") as stream:
        archive_hash = hashlib.file_digest(stream, "sha256").hexdigest()
    if archive_hash != ARCHIVE_SHA:
        raise ValueError("Source archive checksum mismatch")
    records = read_metadata(args.source_dir)
    meshes = []
    with zipfile.ZipFile(archive_path) as archive:
        for index, record in enumerate(records, 1):
            member = "isa_BP3D_4.0_obj_99/" + record["elementId"] + ".obj"
            data = archive.read(member)
            vertices, triangles = read_obj(data)
            record.update(pieceId=index, member=member, sha256=hashlib.sha256(data).hexdigest(),
                          vertexCount=len(vertices), triangleCount=len(triangles),
                          sourceBounds=[vertices.min(axis=0).tolist(), vertices.max(axis=0).tolist()])
            meshes.append((vertices, triangles))
    all_vertices = np.vstack([vertices for vertices, _ in meshes])
    xmin, zmin = all_vertices[:, [0, 2]].min(axis=0)
    xmax, zmax = all_vertices[:, [0, 2]].max(axis=0)
    margin = 24
    scale = min((args.width - margin * 2) / (xmax - xmin), (args.height - margin * 2) / (zmax - zmin))
    cx, cz = (xmin + xmax) / 2, (zmin + zmax) / 2
    output = {
        "format": "ironlog_named_anatomy_v1", "viewBox": [0, 0, args.width, args.height],
        "source": {"project": "BodyParts3D", "release": "20130619", "archiveUrl": BASE + archive_path.name,
                   "archiveSha256": archive_hash, "license": "CC-BY-4.0", "licenseUrl": "https://dbarchive.biosciencedbc.jp/en/bodyparts3d/lic.html", "attribution": CREDIT,
                   "metadataSha256": {name: hashlib.sha256((args.source_dir / name).read_bytes()).hexdigest() for name in ("isa_parts_list_e.txt", "isa_element_parts.txt")}},
        "validationStatus": "Source identities and raster/contour invariants verified; anatomy and completeness not manually vetted.",
        "exposure": "Skin removed; nearest selected named muscle only. Unselected anatomy cannot occlude.",
        "knownMissingGeometry": ["latissimus dorsi", "rectus abdominis"],
        "excludedContext": ["skin", "head", "hands", "feet", "skeleton", "unselected muscles"],
        "quantization": {"pixelSizeMm": 1 / scale, "contourGridStepPixels": 0.5,
                         "guarantee": "Exact pixel-center occupancy roundtrip; no anatomical precision or subpixel boundary fidelity implied."},
        "transform": {"mmToPixels": scale, "centerXmm": cx, "centerZmm": cz,
                      "front": "u=(x-centerX)*scale+width/2; v=-(z-centerZ)*scale+height/2; nearest=min(y)",
                      "back": "u=-(x-centerX)*scale+width/2; v=-(z-centerZ)*scale+height/2; nearest=max(y)"},
        "pieces": records, "views": {},
        "generator": {"python": platform.python_version(), "packages": {name: importlib.metadata.version(name) for name in ("numpy", "Pillow", "numba", "scipy", "scikit-image")}},
    }
    preview = Image.new("RGB", (args.width * 2, args.height + 90), color(0))
    draw = ImageDraw.Draw(preview)
    detail_keys = ("bicepsLong", "bicepsShort", "brachialis", "tricepsLong", "tricepsLateral", "tricepsMedial", "vastusIntermedius")
    detail_preview = Image.new("RGB", (len(detail_keys) * 200, 760), color(0))
    detail_draw = ImageDraw.Draw(detail_preview)
    validation = {}
    for side_index, side in enumerate(("front", "back")):
        labels = np.zeros((args.height, args.width), dtype=np.uint16)
        depth = np.full(labels.shape, np.inf)
        projections, isolated = [], []
        for record, (vertices, triangles) in zip(records, meshes):
            projected = vertices.copy()
            projected[:, 0] = (vertices[:, 0] - cx) * scale * (1 if side == "front" else -1) + args.width / 2
            projected[:, 1] = -(vertices[:, 2] - cz) * scale + args.height / 2
            projected[:, 2] = vertices[:, 1] * (1 if side == "front" else -1)
            projections.append(projected)
            rasterize(projected, triangles, record["pieceId"], labels, depth)
        Image.fromarray(labels).save(args.artifacts_dir / f"named_anatomy_{side}_ids.png")
        surface, reconstruction = [], np.zeros_like(labels)
        for record, projected, (_, triangles) in zip(records, projections, meshes):
            label = record["pieceId"]
            visible = labels == label
            if visible.any():
                geometry = contour_path(visible)
                surface.append({"pieceId": label, **geometry})
                reconstruction[visible] += 1
            if record["detail"]:
                single = np.zeros_like(labels)
                rasterize(projected, triangles, label, single, np.full(labels.shape, np.inf))
                mask = single == label
                geometry = contour_path(mask)
                if geometry["bounds"] is not None:
                    x0, y0, x1, y1 = geometry["bounds"]
                    Image.fromarray((mask[y0:y1, x0:x1] * 255).astype(np.uint8)).save(args.artifacts_dir / "isolated" / f"{side}-{record['elementId']}.png")
                    if record["anatomicalSide"] == "right" and record["muscleKey"] in detail_keys:
                        column = detail_keys.index(record["muscleKey"])
                        tile = np.zeros((y1 - y0, x1 - x0, 3), dtype=np.uint8)
                        tile[:] = color(0)
                        tile[mask[y0:y1, x0:x1]] = [80, 124, 175]
                        tile[visible[y0:y1, x0:x1]] = [110, 228, 190]
                        picture = Image.fromarray(tile)
                        picture.thumbnail((170, 290), resample=Image.Resampling.NEAREST)
                        left = column * 200 + (200 - picture.width) // 2
                        top = side_index * 380 + 65
                        detail_preview.paste(picture, (left, top))
                        detail_draw.text((column * 200 + 8, side_index * 380 + 8), f"{side} / {record['muscleKey']}", fill="white")
                        detail_draw.text((column * 200 + 8, side_index * 380 + 27), f"{record['elementId']}: visible {visible.sum()/max(1,mask.sum()):.1%}", fill="#bec8d0")
                        detail_draw.text((column * 200 + 8, side_index * 380 + 44), "Green: selected surface; blue: hidden", fill="#bec8d0")
                isolated.append({"pieceId": label, **geometry,
                                 "visibleInSurfacePixels": int(visible.sum()),
                                 "surfaceVisibleFraction": float(visible.sum() / max(1, mask.sum())),
                                 "viewMeaning": "Isolated source mesh; neighboring structures intentionally removed."})
        if reconstruction.max() > 1 or not np.array_equal(reconstruction > 0, labels > 0):
            raise ValueError("Surface masks overlap or lost occupancy")
        output["views"][side] = {"surface": surface, "isolated": isolated, "idMap": f"named_anatomy_{side}_ids.png"}
        palette = np.array([color(index) for index in range(len(records) + 1)], dtype=np.uint8)
        rgb = palette[labels]
        edge = np.zeros_like(labels, dtype=bool)
        edge[1:] |= labels[1:] != labels[:-1]
        edge[:, 1:] |= labels[:, 1:] != labels[:, :-1]
        rgb[edge & (labels > 0)] = [35, 42, 48]
        preview.paste(Image.fromarray(rgb), (side_index * args.width, 65))
        draw.text((side_index * args.width + 24, 12), side.upper() + " / source identity colors", fill="white")
        draw.text((side_index * args.width + 24, 30), "Selected muscle layer; missing lats/rectus abs; not clinically vetted", fill="#bfc8d0")
        validation[side] = {"occupiedPixels": int((labels > 0).sum()), "surfacePieces": len(surface),
                            "isolatedPieces": len(isolated), "surfaceOverlapPixels": int((reconstruction > 1).sum()),
                            "contourRoundtripMismatchPixels": sum(item["roundtripMismatchPixels"] for item in surface + isolated),
                            "surfaceContourPoints": sum(item["pointCount"] for item in surface)}
        print(side, validation[side], flush=True)
    output["validation"] = validation
    # The surface is incomplete and is deliberately not distributed as app artwork.
    (args.artifacts_dir / "surface-audit.json").write_text(json.dumps(output, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    details = dict(output)
    details["usage"] = "selectedMuscleDetailOnly"
    details["exposure"] = "Each path is one isolated named source structure; all neighboring anatomy is removed. Not an exposed surface map."
    details["pieces"] = [record for record in records if record["detail"]]
    details["views"] = {side: {"isolated": view["isolated"]} for side, view in output["views"].items()}
    details["occlusionAudit"] = {"selectedContextPieceCount": len(records), "surfaceDistributed": False,
                                 "meaning": "Visibility fractions are diagnostics of an incomplete selected-muscle source set, not anatomical visibility certification or recovery scores."}
    asset = args.output_dir / "named_anatomy_v1.json"
    asset.write_text(json.dumps(details, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    # Remove only the obsolete generated files from earlier prototype runs.
    for side in ("front", "back"):
        obsolete = args.output_dir / f"named_anatomy_{side}_ids.png"
        if obsolete.exists():
            obsolete.unlink()
    (args.output_dir / "ATTRIBUTION.txt").write_text(CREDIT + "\nLicense: https://creativecommons.org/licenses/by/4.0/\nSource: " + BASE + "\nChanges: named source meshes projected to isolated muscle detail masks and even-odd contours. All surrounding anatomy removed. Not a complete body overview; not manually anatomically vetted.\n", encoding="utf-8")
    preview.save(args.artifacts_dir / "surface-preview.png")
    detail_preview.save(args.artifacts_dir / "isolated-preview.png")
    (args.artifacts_dir / "validation.json").write_text(json.dumps({"assetBytes": asset.stat().st_size, "assetSha256": hashlib.sha256(asset.read_bytes()).hexdigest(), "pieceCount": len(records), "validation": validation}, indent=2), encoding="utf-8")
    print("asset", asset, "bytes", asset.stat().st_size, "pieces", len(records), flush=True)


if __name__ == "__main__":
    main()
