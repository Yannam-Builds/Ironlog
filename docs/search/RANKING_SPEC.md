# IronLog exercise search ranking (v1)

One contract for Android and web. The platform indexes (AppSearch on Android, MiniSearch on web) only find candidates. IronLog's rules below choose the order.

Given the same catalog, query and filters, every platform returns the same ordered exercise IDs. The executable reference is `tools/search/ironlog_search_ref.py`. The shared cases are in `docs/search/search-fixture.json`, and the expected top 10 per case is in `docs/search/search-golden.json`. Both platforms' tests must reproduce the golden IDs, tiers, scores and matched aliases exactly.

## 1. Pipeline

1. **Normalise** the query (section 2) and **plan** it into meaningful words with abbreviation alternatives and bounded typo corrections (sections 4 and 6).
2. **Retrieve candidates** from a platform index, or from the in-memory fallback, which uses the same token map as the reference (section 9).
   - Always add exact name and exact alias lookups, so a T0/T1 result can never be dropped during retrieval.
   - Retrieval may return extra exercises, but it must never drop one the ranker would accept.
3. **Filter strictly** with the caller's existing equipment and muscle filters before indexing. The index, its typo vocabulary and the ranking all cover exactly the list being searched, so corrections only point at exercises the user can reach.
4. **Score and sort** (sections 5, 7 and 8).
5. The **empty query** returns the caller's list unchanged, so browsing order is preserved.

## 2. Normalisation

1. NFKD, then drop combining marks.
2. Split lower→upper camel case into two words (`chinUp` → `chin Up`).
3. Lowercase.
4. Delete `'` and `’`, so "Farmer's" becomes "farmers".
5. Replace each run of non-`[a-z0-9]` characters with one space, then trim.

Tokens are the space-separated parts. The compact form removes the spaces (`push up` → `pushup`).

**Stem:**
- `ies` → `y` when the length is over 4;
- drop `es` after `ss`, `x`, `z`, `ch` or `sh` when the length is over 4;
- otherwise drop a final `s` when the length is at least 3 and the word doesn't end in `ss` or `us`.

## 3. Documents

Each exercise contributes:
- its name tokens;
- each alias, as an original string, a normalised form and tokens;
- metadata tokens by kind, matched in this order: `primary` muscles (including the legacy `primaryMuscle`), `equipment`, `pattern` (movement pattern), `category`, `secondary` muscles and `difficulty`.

`content_count` is the number of name tokens that aren't stop words, with a minimum of 1.

## 4. Abbreviations (reviewed list)

`bb` barbell · `bw` bodyweight · `cg` close grip · `db` dumbbell · `dl` deadlift · `ghr` glute ham raise · `hspu` handstand push up · `kb` kettlebell · `ohp` overhead press · `rdl` romanian deadlift · `sl` single leg **or** stiff leg (ambiguous: both kept, neither preferred) · `sldl` stiff leg deadlift · `wg` wide grip.

- A key expands only when it is a whole query token.
- When the query word is a key, a name that spells the key ("DB") and a name that expands it ("Dumbbell") both match at `quality × 9 ÷ 10`, so an abbreviation never outranks an unabbreviated match.
- Exact names and exact aliases (T0/T1) are decided before abbreviations apply.
- Adding a key needs a fixture case.

## 5. Match quality (integers)

| Match | Points |
|---|---|
| Exact token | 100 |
| Same stem | 98 |
| Two adjacent tokens joined (`pushup` vs `push up`, or the reverse for two query words) | 95 |
| Prefix (word length ≥ 2, or a single letter that is the last word typed) | 80 |
| Typo, distance 1 | 60 |
| Typo of a word prefix, distance 1 | 50 |
| Typo, distance 2 | 45 |

Metadata points per word that only metadata accounts for: primary 40 · equipment 35 · pattern 30 · category 25 · secondary 20 · difficulty 15.

Metadata bonus for every query word that also matches metadata: primary +4 · equipment +3 · pattern +2 · secondary +2 · category +1 · difficulty +1. With other signals equal, a **primary muscle beats a secondary one**.

## 6. Query plan

- **Stop words** are `a an and at for in of on or the to with`.
- **Meaningful words** are the tokens that aren't stop words and are at least 2 characters long, or are digits, or appear in a multi-word query. A single letter inside a longer query must match a whole token ("t bar row"); if it is the last word, it may match as a prefix.
- A query that is **one character**, or **only stop words**, matches only names that start with it.
- **Typo recovery** is bounded and runs once per word against the searched list's vocabulary (name and alias tokens), never per exercise. It runs only when all of these hold:
  - the word has no exact, stem or prefix hit in the vocabulary;
  - it is not an abbreviation key;
  - it is at least 4 characters long.
- **Typo threshold:** a word of 4–7 characters allows distance 1, and 8 or more allows distance 2. The distance is the restricted Damerau–Levenshtein (optimal string alignment) distance, the same algorithm as Apache Commons Text 1.15.0 `DamerauLevenshteinDistance(threshold)`.
- **Prefix typos** compare the word with the token's first `len−1 … len+1` characters at distance 1.
- At most 6 corrections are kept per word, ordered by distance, then higher quality, then length difference, then the token.

## 7. Tiers (lower ranks first)

| Tier | Meaning |
|---|---|
| T0 exact name | normalised or compact name equals the query |
| T1 exact alias | normalised or compact alias equals the query; the alias is shown |
| T2 name prefix | every word matched in the name, without typos or abbreviations, and the name starts with the query |
| T3 all words | every meaningful word matched in the name, or in one alias, without typos or abbreviations, in any order |
| T4 abbreviated | as T3, with at least one abbreviation |
| T5 typo | as T3, with at least one typo correction |
| T6 metadata | every word accounted for, at least one only through metadata (equipment, pattern, muscles, category, difficulty) |
| T7 partial | at least 2 words; at least half accounted for; and one anchor word, meaning a name or alias hit that isn't a typo and is an abbreviation, scores at least 95 (exact, stem or compound), or is 3+ letters long. "be zz" finds nothing; "ben zz" may list Bench Press below every full match |

Anything else is excluded. For **source choice**, the canonical name and each alias are scored separately. The source with the most matched words wins, then the higher summed quality, with the name preferred on a tie. When an alias wins, it is reported as the matched alias.

## 8. Score within a tier and sort

`score` is the sum of:
- the word qualities;
- metadata points (section 5);
- name density, `100 × distinct matched source tokens ÷ content_count`, which is not added in T7;
- +15 when the matched positions follow the query order (two or more words);
- +10 when the first query word matches the source's first token;
- −20 when the source is an alias;
- the metadata bonus.

T0 and T1 score 1000. The **sort key** is `(tier ↑, score ↓, content_count ↑, normalised name ↑, id ↑)`. Strings compare by UTF-16 code unit, which equals code points for the ASCII forms used here. Results are unique by exercise ID.

## 9. Retrieval and index lifecycle

- **Fallback token map.** Name tokens, alias tokens, metadata tokens, joined adjacent name and alias token pairs, and the stems of all of these each map to exercise IDs. Retrieval looks up, by prefix, every word, its stem, each abbreviation token, each typo correction, and each joined pair of adjacent query words. Because these are exactly the terms the ranker can accept, the fallback is a proven superset.
- **Platform index.** AppSearch or MiniSearch receives the same expanded terms. Its hits are unioned with exact name and alias lookups.
- **Recall.** The fixture checks that every case's top 10 from a full scan is present after retrieval. A miss here is a retrieval bug; a wrong order is a ranking bug.
- **Unavailable index.** When the platform index is empty, stale, rebuilding or failing, search uses the in-memory fallback. Index work never blocks startup or opening a picker.
- **Refresh.** Rebuild the index after catalog seeding or updates, and after custom exercise create, edit, delete and restore. The index is disposable. ObjectBox, or Dexie on web, stays the source of truth, and no schema migration is involved.

## 10. Fixture expectation keys

| Key | Meaning |
|---|---|
| `top1` | first result ID |
| `matchedAlias` | alias reported for the first result |
| `inTop {n, ids}` | each ID appears within the first n |
| `notInTop {n, ids}` | none of the IDs appears within the first n |
| `before [[a, b]]` | a ranks above b |
| `topAllContainTokens {n, tokens}` | each of the first n has every token (stem or prefix) in its name or one alias |
| `topNameStartsWith` | each of the first n names starts with the prefix |
| `empty` | no results |
| `minResults` | at least this many results |
| `filter {equipment \| muscle}` | strict filter; muscle means primary or secondary |
| `indexUnavailable` | run through the fallback path |
