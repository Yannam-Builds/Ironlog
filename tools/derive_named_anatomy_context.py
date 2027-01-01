"""Add licensed skin context in the existing named-detail projection; never an overview map.

Run: python tools/derive_named_anatomy_context.py
Requires the pinned source archive and derive_named_anatomy dependencies.
"""
from pathlib import Path
import hashlib
import json
import re
import zipfile
import numpy as np
from PIL import Image
import derive_named_anatomy as d

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "artifacts/anatomy-source-20261018"
ASSETS = ROOT / "app/src/main/assets/ironlog/anatomy"
AUDIT = ROOT / "artifacts/anatomy-context-20261026"


def main():
    AUDIT.mkdir(parents=True, exist_ok=True)
    archive = SOURCE / "isa_BP3D_4.0_obj_99.zip"
    assert hashlib.file_digest(archive.open("rb"), "sha256").hexdigest() == d.ARCHIVE_SHA
    rows = [line.split("\t") for line in (SOURCE / "isa_element_parts.txt").read_text(encoding="utf-8-sig").splitlines()]
    assert [row for row in rows if row[0] == "FMA7163"] == [["FMA7163", "skin", "FJ2810"]]
    named = json.loads((ASSETS / "named_anatomy_v1.json").read_text(encoding="utf-8"))
    with zipfile.ZipFile(archive) as stream:
        raw = stream.read("isa_BP3D_4.0_obj_99/FJ2810.obj")
    vertices, triangles = d.read_obj(raw)
    scale = named["transform"]["mmToPixels"]
    cx, cz = named["transform"]["centerXmm"], named["transform"]["centerZmm"]
    output = {"format": "ironlog_named_anatomy_context_v1", "usage": "Neutral skin context for named detail only; not muscle or recovery evidence",
              "conceptId": "FMA7163", "elementId": "FJ2810", "sourceName": "skin",
              "source": named["source"], "sourceMeshSha256": hashlib.sha256(raw).hexdigest(),
              "namedAssetSha256": hashlib.sha256((ASSETS / "named_anatomy_v1.json").read_bytes()).hexdigest(),
              "transform": named["transform"], "views": {}}
    for side in ("front", "back"):
        projected = vertices.copy()
        projected[:, 0] = (vertices[:, 0] - cx) * scale * (1 if side == "front" else -1) + 384
        projected[:, 1] = -(vertices[:, 2] - cz) * scale + 768
        projected[:, 2] = vertices[:, 1] * (1 if side == "front" else -1)
        origin = np.floor(projected[:, :2].min(axis=0)).astype(int) - 4
        end = np.ceil(projected[:, :2].max(axis=0)).astype(int) + 4
        projected[:, :2] -= origin
        mask = np.zeros((int(end[1]-origin[1]), int(end[0]-origin[0])), dtype=np.uint16)
        d.rasterize(projected, triangles, 1, mask, np.full(mask.shape, np.inf))
        geometry = d.contour_path(mask > 0)
        # Preserve exact existing named coordinate space, including negative head Y.
        tokens = re.findall(r"[MLZ]|-?\d+(?:\.\d+)?", geometry["path"])
        axis = 0
        shifted = []
        for token in tokens:
            if token in ("M", "L", "Z"):
                shifted.append(token)
                if token != "Z": axis = 0
            else:
                shifted.append(f"{float(token) + int(origin[axis]):g}")
                axis = 1 - axis
        geometry["path"] = " ".join(shifted)
        geometry["coordinateOrigin"] = origin.tolist()
        geometry["bounds"] = [int(origin[0]), int(origin[1]), int(end[0]), int(end[1])]
        output["views"][side] = geometry
        assert geometry["roundtripMismatchPixels"] == 0
        Image.fromarray(((mask > 0) * 255).astype(np.uint8)).save(AUDIT / f"skin-{side}.png")
    target = ASSETS / "named_anatomy_context_v1.json"
    target.write_text(json.dumps(output, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    print(target, target.stat().st_size, hashlib.sha256(target.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
