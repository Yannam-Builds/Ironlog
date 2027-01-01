"""Run docs/search/search-fixture.json against the reference ranker and the legacy searches.

    python tools/search/run_fixture.py             # report + check expectations
    python tools/search/run_fixture.py --golden    # also (re)write docs/search/search-golden.json

Recall (the retrieval stage keeps every full-scan result in the top 10) is reported separately
from ranking (the final order meets each expectation), so a miss can be traced to its stage.
"""
from __future__ import annotations

import json
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from ironlog_search_ref import Index, legacy_android, legacy_web, norm, stem, tokens  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
FIXTURE = json.loads((ROOT / "docs/search/search-fixture.json").read_text(encoding="utf-8"))
CATALOG = json.loads((ROOT / "docs/search/catalog-snapshot.json").read_text(encoding="utf-8"))["exercises"]
GOLDEN = ROOT / "docs/search/search-golden.json"
GOLDEN_DEPTH = 10


def passes_filter(ex: dict, flt: dict | None) -> bool:
    if not flt:
        return True
    if "equipment" in flt and ex["equipment"].lower() != flt["equipment"].lower():
        return False
    if "muscle" in flt:
        muscle = flt["muscle"].lower()
        if muscle not in [m.lower() for m in ex["primaryMuscles"] + ex["secondaryMuscles"]]:
            return False
    return True


def contains_tokens(ex: dict, wanted: list[str]) -> bool:
    sources = [tokens(ex["name"])] + [tokens(a) for a in ex["aliases"]]
    return any(all(any(stem(t) == stem(w) or t.startswith(w) for t in toks) for w in wanted) for toks in sources)


def check(case: dict, ids: list[str], aliases: dict[str, str | None], by_id: dict) -> list[str]:
    fails = []
    if case.get("empty"):
        if ids:
            fails.append(f"expected no results, got {ids[:3]}")
        return fails
    if not ids:
        return ["no results"]
    if "top1" in case and ids[0] != case["top1"]:
        fails.append(f"top1 {ids[0]} != {case['top1']}")
    if "matchedAlias" in case and aliases.get(ids[0]) != case["matchedAlias"]:
        fails.append(f"matchedAlias {aliases.get(ids[0])!r} != {case['matchedAlias']!r}")
    if "inTop" in case:
        n = case["inTop"]["n"]
        missing = [i for i in case["inTop"]["ids"] if i not in ids[:n]]
        if missing:
            fails.append(f"missing from top{n}: {missing}")
    if "notInTop" in case:
        n = case["notInTop"]["n"]
        present = [i for i in case["notInTop"]["ids"] if i in ids[:n]]
        if present:
            fails.append(f"unexpected in top{n}: {present}")
    for a, b in case.get("before", []):
        if a not in ids or (b in ids and ids.index(a) > ids.index(b)):
            fails.append(f"{a} should rank before {b}")
    if "topAllContainTokens" in case:
        n, wanted = case["topAllContainTokens"]["n"], case["topAllContainTokens"]["tokens"]
        bad = [i for i in ids[:n] if not contains_tokens(by_id[i], wanted)]
        if bad or len(ids) < n:
            fails.append(f"top{n} lacking {wanted}: {[by_id[i]['name'] for i in bad]}")
    if "topNameStartsWith" in case:
        n, p = case["topNameStartsWith"]["n"], case["topNameStartsWith"]["prefix"]
        bad = [i for i in ids[:n] if not norm(by_id[i]["name"]).startswith(p)]
        if bad:
            fails.append(f"top{n} not starting {p!r}: {[by_id[i]['name'] for i in bad]}")
    if "minResults" in case and len(ids) < case["minResults"]:
        fails.append(f"only {len(ids)} results < {case['minResults']}")
    if case.get("filter"):
        bad = [i for i in ids if not passes_filter(by_id[i], case["filter"])]
        if bad:
            fails.append(f"filter leaked {bad[:3]}")
    return fails


def top_relevance(case: dict, ids: list[str], aliases, by_id) -> tuple[bool | None, bool | None]:
    """(top-1 relevant, top-5 relevant) or None when the case has no positive target."""
    if case.get("empty"):
        return (not ids, not ids)
    if "top1" in case:
        return (bool(ids) and ids[0] == case["top1"], case["top1"] in ids[:5])
    if "topAllContainTokens" in case:
        wanted = case["topAllContainTokens"]["tokens"]
        return (bool(ids) and contains_tokens(by_id[ids[0]], wanted),
                bool(ids[:5]) and all(contains_tokens(by_id[i], wanted) for i in ids[:5]))
    if "inTop" in case:
        want = case["inTop"]["ids"]
        return (bool(ids) and ids[0] in want, all(i in ids[:5] for i in want[:5]))
    return (None, None)


def main() -> None:
    by_id = {e["id"]: e for e in CATALOG}
    t0 = time.perf_counter()
    index = Index(CATALOG)
    build_ms = (time.perf_counter() - t0) * 1000
    results = {"reference": [], "legacy-android": [], "legacy-web": []}
    golden = {"catalogSize": len(CATALOG), "depth": GOLDEN_DEPTH, "cases": {}}
    recall_misses = []
    for case in FIXTURE["cases"]:
        flt = case.get("filter")
        pool_ids = {e["id"] for e in CATALOG if passes_filter(e, flt)}
        pool = [e for e in CATALOG if e["id"] in pool_ids]
        # 1/9: the index (and its typo vocabulary) covers exactly the list being searched.
        case_index = index if len(pool) == len(CATALOG) else Index(pool)
        full = case_index.search(case["query"], full_scan=True)
        hits = case_index.search(case["query"])
        full_ids, ids = [h.id for h in full], [h.id for h in hits]
        if full_ids[:GOLDEN_DEPTH] != ids[:GOLDEN_DEPTH]:
            recall_misses.append((case["id"], [i for i in full_ids[:GOLDEN_DEPTH] if i not in ids]))
        aliases = {h.id: h.matched_alias for h in hits}
        results["reference"].append((case, ids, aliases))
        results["legacy-android"].append((case, legacy_android(pool, case["query"]), {}))
        results["legacy-web"].append((case, legacy_web(pool, case["query"]), {}))
        golden["cases"][case["id"]] = [
            {"id": h.id, "tier": h.tier, "score": h.score, "matchedAlias": h.matched_alias}
            for h in hits[:GOLDEN_DEPTH]] + ([{"total": len(hits)}])

    print(f"catalog {len(CATALOG)} exercises; reference index build {build_ms:.1f} ms (Python)")
    print(f"recall: {len(FIXTURE['cases']) - len(recall_misses)}/{len(FIXTURE['cases'])} cases keep the full-scan top {GOLDEN_DEPTH}"
          + ("" if not recall_misses else f"; misses {recall_misses}"))
    print()
    print(f"{'algorithm':16} {'cases pass':>11} {'top-1 rel.':>11} {'top-5 rel.':>11}")
    for name, rows in results.items():
        passed = t1 = t5 = n1 = n5 = 0
        for case, ids, aliases in rows:
            ok = not check(case, ids, aliases, by_id) if name == "reference" else not [
                f for f in check(case, ids, {i: None for i in ids}, by_id) if not f.startswith("matchedAlias")]
            passed += ok
            r1, r5 = top_relevance(case, ids, aliases, by_id)
            if r1 is not None:
                n1 += 1; t1 += r1
            if r5 is not None:
                n5 += 1; t5 += r5
        print(f"{name:16} {passed:>5}/{len(rows):<5} {t1:>5}/{n1:<5} {t5:>5}/{n5:<5}")
    print()
    failures = 0
    for case, ids, aliases in results["reference"]:
        fails = check(case, ids, aliases, by_id)
        mark = "ok  " if not fails else "FAIL"
        failures += bool(fails)
        top = ", ".join(f"{by_id[i]['name']}" + (f" [{aliases[i]}]" if aliases.get(i) else "") for i in ids[:3])
        print(f"{mark} {case['id']:34} {case['query']!r:26} -> {top}")
        for f in fails:
            print(f"       {f}")
    if "--legacy-detail" in sys.argv:
        for name in ("legacy-android", "legacy-web"):
            print(f"\n{name} failures:")
            for case, ids, _ in results[name]:
                fails = [f for f in check(case, ids, {i: None for i in ids}, by_id) if not f.startswith("matchedAlias")]
                if fails:
                    print(f"  {case['id']:34} {fails[0]}")
    if "--golden" in sys.argv:
        GOLDEN.write_text(json.dumps(golden, indent=1) + "\n", encoding="utf-8", newline="\n")
        print(f"\nwrote {GOLDEN.relative_to(ROOT)}")
    sys.exit(1 if failures or recall_misses else 0)


if __name__ == "__main__":
    main()
