"""Build the shared search catalog snapshot used by Android, web and the Python reference.

It reproduces what a fresh Android install holds after seeding: exerciseLibrary.json plus the
exercise_catalog_names_v1 update (alternate names on existing IDs, two additions), then appends the
fixture's custom exercises. Only fields that search and filters read are kept.

    python tools/search/build_snapshot.py            # writes docs/search/catalog-snapshot.json
    python tools/search/build_snapshot.py --check    # fails if the committed snapshot is stale
"""
import hashlib
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/main/assets"
OUT = ROOT / "docs/search/catalog-snapshot.json"
FIXTURE = ROOT / "docs/search/search-fixture.json"

FIELDS = ("id", "name", "aliases", "equipment", "category", "movementPattern", "difficulty",
          "primaryMuscles", "secondaryMuscles", "isCustom")


def norm_key(name: str) -> str:
    out, prev_us = [], False
    for ch in name.strip().lower():
        if ch.isascii() and ch.isalnum():
            out.append(ch); prev_us = False
        elif not prev_us:
            out.append("_"); prev_us = True
    return "".join(out).rstrip("_")


def slim(entry: dict, custom: bool = False) -> dict:
    primary = list(entry.get("primaryMuscles") or [])
    if entry.get("primaryMuscle") and entry["primaryMuscle"] not in primary:
        primary.insert(0, entry["primaryMuscle"])
    return {
        "id": entry["id"],
        "name": entry["name"].strip(),
        "aliases": [a for a in (entry.get("aliases") or []) if a and a != entry["name"]],
        "equipment": entry.get("equipment") or "",
        "category": entry.get("category") or "",
        "movementPattern": entry.get("movementPattern") or "",
        "difficulty": entry.get("difficulty") or "",
        "primaryMuscles": primary,
        "secondaryMuscles": list(entry.get("secondaryMuscles") or []),
        "isCustom": custom,
    }


def build() -> list:
    library = json.loads((ASSETS / "exerciseLibrary.json").read_text(encoding="utf-8"))["exercises"]
    rows, seen = [], set()
    for entry in library:
        if not (entry.get("name") or "").strip():
            continue
        key = norm_key(entry["name"])
        if key in seen:
            continue
        seen.add(key)
        rows.append(slim(entry))
    update = json.loads((ASSETS / "ironlog/exercise_catalog_names_v1.json").read_text(encoding="utf-8"))
    by_id = {r["id"]: r for r in rows}
    by_name = {}
    for r in rows:
        by_name.setdefault(norm_key(r["name"]), []).append(r)
    for item in update["aliases"]:
        target = by_id.get(item["id"]) or (by_name.get(norm_key(item["name"])) or [None, None])[0]
        if target is None or item["alias"] == target["name"] or item["alias"] in target["aliases"]:
            continue
        target["aliases"].append(item["alias"])
    ids = {r["id"] for r in rows}
    for entry in update["additions"]:
        if entry["id"] in ids or norm_key(entry["name"]) in seen:
            continue
        rows.append(slim(entry))
        ids.add(entry["id"]); seen.add(norm_key(entry["name"]))
    fixture = json.loads(FIXTURE.read_text(encoding="utf-8")) if FIXTURE.exists() else {}
    for custom in fixture.get("customExercises", []):
        rows.append(slim(custom, custom=True))
    return [{k: r[k] for k in FIELDS} for r in rows]


def main() -> None:
    rows = build()
    text = json.dumps({"exercises": rows}, ensure_ascii=False, indent=0, sort_keys=False) + "\n"
    digest = hashlib.sha256(text.encode("utf-8")).hexdigest()
    if "--check" in sys.argv:
        current = OUT.read_text(encoding="utf-8") if OUT.exists() else ""
        if current != text:
            sys.exit("catalog snapshot is stale; run python tools/search/build_snapshot.py")
        print(f"snapshot current: {len(rows)} exercises sha256 {digest[:16]}")
        return
    OUT.write_text(text, encoding="utf-8", newline="\n")
    print(f"wrote {OUT.relative_to(ROOT)}: {len(rows)} exercises sha256 {digest[:16]}")


if __name__ == "__main__":
    main()
