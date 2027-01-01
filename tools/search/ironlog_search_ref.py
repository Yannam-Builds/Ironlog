"""IronLog exercise search: executable reference for docs/search/RANKING_SPEC.md.

Android (Kotlin) and web (TypeScript) implement the same rules and must return the same ordered
exercise IDs for the same catalog, query and filters. All scores are integers so no platform's
floating point can change an order. Every rule here has a section number in the spec.
"""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass, field

# 2. Normalisation ----------------------------------------------------------------------------
_CAMEL = re.compile(r"([a-z])([A-Z])")
_NON_ALNUM = re.compile(r"[^a-z0-9]+")


def norm(value: str) -> str:
    text = unicodedata.normalize("NFKD", value or "")
    text = "".join(ch for ch in text if not unicodedata.category(ch).startswith("M"))
    text = _CAMEL.sub(r"\1 \2", text).lower()
    text = text.replace("'", "").replace("’", "")
    return _NON_ALNUM.sub(" ", text).strip()


def tokens(value: str) -> list[str]:
    n = norm(value)
    return n.split(" ") if n else []


def stem(token: str) -> str:
    if len(token) > 4 and token.endswith("ies"):
        return token[:-3] + "y"
    if len(token) > 4 and token.endswith(("sses", "xes", "zes", "ches", "shes")):
        return token[:-2]
    if len(token) >= 3 and token.endswith("s") and not token.endswith(("ss", "us")):
        return token[:-1]
    return token


STOP_WORDS = frozenset({"a", "an", "and", "at", "for", "in", "of", "on", "or", "the", "to", "with"})

# 4. Reviewed abbreviations. A key expands only when it is a whole query token. Each value lists the
# alternatives; ambiguous keys list more than one and neither is preferred.
ABBREVIATIONS: dict[str, tuple[tuple[str, ...], ...]] = {
    "bb": (("barbell",),),
    "bw": (("bodyweight",),),
    "cg": (("close", "grip"),),
    "db": (("dumbbell",),),
    "dl": (("deadlift",),),
    "ghr": (("glute", "ham", "raise"),),
    "hspu": (("handstand", "push", "up"),),
    "kb": (("kettlebell",),),
    "ohp": (("overhead", "press"),),
    "rdl": (("romanian", "deadlift"),),
    "sl": (("single", "leg"), ("stiff", "leg")),
    "sldl": (("stiff", "leg", "deadlift"),),
    "wg": (("wide", "grip"),),
}

# 5. Match quality points ----------------------------------------------------------------------
Q_EXACT, Q_STEM, Q_COMPOUND, Q_PREFIX, Q_TYPO1, Q_TYPO_PREFIX, Q_TYPO2 = 100, 98, 95, 80, 60, 50, 45
ALIAS_PENALTY = 20
META_KINDS = ("primary", "equipment", "pattern", "category", "secondary", "difficulty")
META_POINTS = {"primary": 40, "equipment": 35, "pattern": 30, "category": 25, "secondary": 20, "difficulty": 15}
META_BONUS = {"primary": 4, "equipment": 3, "pattern": 2, "category": 1, "secondary": 2, "difficulty": 1}

# 7. Tiers (lower ranks first)
T_EXACT_NAME, T_EXACT_ALIAS, T_NAME_PREFIX, T_ALL_WORDS, T_ABBREVIATED, T_TYPO, T_METADATA, T_PARTIAL = range(8)
MAX_TYPO_CORRECTIONS = 6


def osa_distance(a: str, b: str, threshold: int) -> int:
    """Restricted Damerau-Levenshtein (optimal string alignment); -1 when above threshold.

    Mirrors org.apache.commons.text.similarity.DamerauLevenshteinDistance(threshold) 1.15.0.
    """
    if abs(len(a) - len(b)) > threshold:
        return -1
    if a == b:
        return 0
    prev2 = None
    prev = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        cur = [i] + [0] * len(b)
        row_min = cur[0]
        for j in range(1, len(b) + 1):
            cost = 0 if a[i - 1] == b[j - 1] else 1
            v = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            if prev2 is not None and i > 1 and j > 1 and a[i - 1] == b[j - 2] and a[i - 2] == b[j - 1]:
                v = min(v, prev2[j - 2] + 1)
            cur[j] = v
            row_min = min(row_min, v)
        if row_min > threshold:
            return -1
        prev2, prev = prev, cur
    d = prev[len(b)]
    return d if d <= threshold else -1


def typo_threshold(word: str) -> int:
    if len(word) < 4:
        return 0
    return 1 if len(word) <= 7 else 2


# 3. Exercise documents ------------------------------------------------------------------------
@dataclass
class Doc:
    id: str
    name: str
    name_norm: str
    name_tokens: list[str]
    aliases: list[tuple[str, str, list[str]]]  # (original, normalised, tokens)
    meta: dict[str, list[str]]                   # kind -> tokens
    content_count: int


def make_doc(ex: dict) -> Doc:
    name_tokens = tokens(ex["name"])
    aliases = [(a, norm(a), tokens(a)) for a in ex.get("aliases") or [] if norm(a)]
    meta = {
        "primary": [t for m in ex.get("primaryMuscles") or [] for t in tokens(m)],
        "secondary": [t for m in ex.get("secondaryMuscles") or [] for t in tokens(m)],
        "equipment": tokens(ex.get("equipment") or ""),
        "pattern": tokens(ex.get("movementPattern") or ""),
        "category": tokens(ex.get("category") or ""),
        "difficulty": tokens(ex.get("difficulty") or ""),
    }
    content = [t for t in name_tokens if t not in STOP_WORDS] or name_tokens
    return Doc(ex["id"], ex["name"], norm(ex["name"]), name_tokens, aliases, meta, max(1, len(content)))


# 6. Query plan --------------------------------------------------------------------------------
@dataclass
class Word:
    text: str
    stem: str
    abbreviations: tuple[tuple[str, ...], ...]
    last: bool = False  # the word being typed: a single letter may still match as a prefix
    typos: dict[str, int] = field(default_factory=dict)        # vocab token -> quality
    typo_prefixes: dict[str, int] = field(default_factory=dict)  # vocab token -> quality


@dataclass
class Plan:
    raw: str
    q: str
    compact: str
    words: list[Word]
    single_char: bool


def build_vocabulary(docs: list[Doc]) -> list[str]:
    vocab = set()
    for d in docs:
        vocab.update(d.name_tokens)
        for _, _, toks in d.aliases:
            vocab.update(toks)
    return sorted(vocab)


def plan_query(raw: str, vocab: list[str]) -> Plan:
    q = norm(raw)
    toks = q.split(" ") if q else []
    # A single letter only counts inside a longer query ("t bar row"), and then only as a whole token.
    meaningful = [t for t in toks if t not in STOP_WORDS and (len(t) >= 2 or t.isdigit() or len(toks) > 1)]
    single_char = len(q) == 1
    words: list[Word] = []
    vocab_set = set(vocab)
    vocab_stems = {stem(v) for v in vocab}
    for i, t in enumerate(meaningful):
        w = Word(t, stem(t), ABBREVIATIONS.get(t, ()), last=(i == len(meaningful) - 1 and toks[-1] == t))
        has_literal = t in vocab_set or stem(t) in vocab_stems or any(v.startswith(t) for v in vocab)
        k = typo_threshold(t)
        if not has_literal and k > 0 and not w.abbreviations:
            found = []
            for v in vocab:
                d = osa_distance(t, v, k)
                if d > 0:
                    found.append((d, abs(len(v) - len(t)), v, Q_TYPO1 if d == 1 else Q_TYPO2, "full"))
                    continue
                if len(v) > len(t):
                    for length in (len(t) - 1, len(t), len(t) + 1):
                        if 0 < length < len(v) and osa_distance(t, v[:length], 1) == 1:
                            found.append((1, abs(len(v) - len(t)), v, Q_TYPO_PREFIX, "prefix"))
                            break
            found.sort(key=lambda f: (f[0], f[3] * -1, f[1], f[2]))
            for _, _, v, quality, kind in found[:MAX_TYPO_CORRECTIONS]:
                (w.typos if kind == "full" else w.typo_prefixes)[v] = quality
        words.append(w)
    return Plan(raw, q, q.replace(" ", ""), words, single_char)


# 8. Matching ----------------------------------------------------------------------------------
@dataclass
class WordHit:
    quality: int
    position: int
    typo: bool = False
    abbreviation: bool = False


def literal_quality(text: str, text_stem: str, toks: list[str], short_prefix: bool = False) -> tuple[int, int]:
    best, pos = 0, -1
    for i, t in enumerate(toks):
        if t == text:
            q = Q_EXACT
        elif stem(t) == text_stem:
            q = Q_STEM
        elif (len(text) >= 2 or short_prefix) and t.startswith(text):
            q = Q_PREFIX
        else:
            q = 0
        if q > best:
            best, pos = q, i
    for i in range(len(toks) - 1):
        joined = toks[i] + toks[i + 1]
        if (joined == text or stem(joined) == text_stem) and Q_COMPOUND > best:
            best, pos = Q_COMPOUND, i
    return best, pos


def word_hit(word: Word, toks: list[str]) -> WordHit | None:
    q, pos = literal_quality(word.text, word.stem, toks, word.last)
    if word.abbreviations:
        # 4. An abbreviation key counts the same whether a name spells it ("DB") or expands it
        # ("Dumbbell"), and always below an unabbreviated match.
        best = WordHit(q * 9 // 10, pos, abbreviation=True) if q else None
        for phrase in word.abbreviations:
            parts = [literal_quality(p, stem(p), toks) for p in phrase]
            if all(p[0] for p in parts):
                hit = WordHit(min(p[0] for p in parts) * 9 // 10, min(p[1] for p in parts), abbreviation=True)
                if best is None or hit.quality > best.quality:
                    best = hit
        return best
    if q:
        return WordHit(q, pos)
    best = None
    for i, t in enumerate(toks):
        quality = word.typos.get(t) or word.typo_prefixes.get(t) or 0
        if quality and (best is None or quality > best.quality):
            best = WordHit(quality, i, typo=True)
    return best


def pair_hits(plan: Plan, toks: list[str]) -> dict[int, WordHit]:
    """Adjacent query words typed apart that the name writes as one token ("push up" -> "pushups")."""
    hits = {}
    for i in range(len(plan.words) - 1):
        joined = plan.words[i].text + plan.words[i + 1].text
        q, pos = literal_quality(joined, stem(joined), toks)
        if q:
            quality = Q_COMPOUND if q == Q_EXACT else q
            hits[i] = hits[i + 1] = WordHit(quality, pos)
    return hits


@dataclass
class Hit:
    id: str
    name: str
    tier: int
    score: int
    name_token_count: int
    name_norm: str
    matched_alias: str | None


def source_match(plan: Plan, toks: list[str]):
    pairs = pair_hits(plan, toks)
    hits = []
    for i, w in enumerate(plan.words):
        h = word_hit(w, toks)
        p = pairs.get(i)
        if p and (h is None or p.quality > h.quality):
            h = p
        hits.append(h)
    return hits


def is_anchor(hit: WordHit, word: Word) -> bool:
    """7. A partial result needs one strong word: exact, stem or compound, or a prefix of 3+ letters."""
    if hit.typo:
        return False
    return hit.abbreviation or hit.quality >= Q_COMPOUND or len(word.text) >= 3


def meta_match(word: Word, doc: Doc) -> str | None:
    for kind in META_KINDS:
        toks = doc.meta[kind]
        if literal_quality(word.text, word.stem, toks)[0] or any(
                all(literal_quality(p, stem(p), toks)[0] for p in phrase) for phrase in word.abbreviations):
            return kind
    return None


def score_doc(plan: Plan, doc: Doc) -> Hit | None:
    q = plan.q
    if not q:
        return None
    if doc.name_norm == q or doc.name_norm.replace(" ", "") == plan.compact:
        return Hit(doc.id, doc.name, T_EXACT_NAME, 1000, doc.content_count, doc.name_norm, None)
    for original, alias_norm, _ in doc.aliases:
        if alias_norm == q or alias_norm.replace(" ", "") == plan.compact:
            return Hit(doc.id, doc.name, T_EXACT_ALIAS, 1000, doc.content_count, doc.name_norm, original)
    if plan.single_char or not plan.words:
        # One letter, or only stop words: a name must start with the typed text.
        if len(q) >= 1 and doc.name_norm.startswith(q) and (plan.single_char or doc.name_norm != q):
            return Hit(doc.id, doc.name, T_NAME_PREFIX, 0, doc.content_count, doc.name_norm, None)
        return None

    # Choose the strongest source: the canonical name or one alias.
    sources = [(None, doc.name_tokens, doc.content_count)] + [
        (orig, toks, max(1, len([t for t in toks if t not in STOP_WORDS]))) for orig, _, toks in doc.aliases]
    best = None
    for alias, toks, count in sources:
        hits = source_match(plan, toks)
        matched = [h for h in hits if h]
        key = (len(matched), sum(h.quality for h in matched), 1 if alias is None else 0)
        if best is None or key > best[0]:
            best = (key, alias, toks, count, hits)
    _, alias, toks, count, hits = best

    metas = [None if h else meta_match(w, doc) for w, h in zip(plan.words, hits)]
    n = len(plan.words)
    source_matched = sum(1 for h in hits if h)
    accounted = source_matched + sum(1 for m in metas if m)
    if source_matched == n:
        if any(h.typo for h in hits):
            tier = T_TYPO
        elif any(h.abbreviation for h in hits):
            tier = T_ABBREVIATED
        elif alias is None and doc.name_norm.startswith(q) and len(q) >= 2:
            tier = T_NAME_PREFIX
        else:
            tier = T_ALL_WORDS
    elif accounted == n:
        tier = T_METADATA
    elif n >= 2 and accounted * 2 >= n and any(h and is_anchor(h, w) for h, w in zip(hits, plan.words)):
        tier = T_PARTIAL
    else:
        return None

    score = sum(h.quality for h in hits if h) + sum(META_POINTS[m] for m in metas if m)
    matched_positions = {h.position for h in hits if h}
    if tier != T_PARTIAL:
        score += 100 * len(matched_positions) // count
    positions = [h.position for h in hits if h]
    if len(positions) >= 2 and positions == sorted(positions):
        score += 15
    if hits and hits[0] and hits[0].position == 0:
        score += 10
    if alias is not None:
        score -= ALIAS_PENALTY
    for w in plan.words:
        kind = meta_match(w, doc)
        if kind:
            score += META_BONUS[kind]
    return Hit(doc.id, doc.name, tier, score, doc.content_count, doc.name_norm, alias)


def sort_key(h: Hit):
    return (h.tier, -h.score, h.name_token_count, h.name_norm, h.id)


class Index:
    """In-memory reference: documents, vocabulary and a token -> ids map for candidate retrieval."""

    def __init__(self, exercises: list[dict]):
        self.docs = [make_doc(e) for e in exercises]
        self.by_id = {d.id: d for d in self.docs}
        self.vocab = build_vocabulary(self.docs)
        self.postings: dict[str, set[str]] = {}
        for d in self.docs:
            toks = set(d.name_tokens)
            for _, _, at in d.aliases:
                toks.update(at)
            for kind_toks in d.meta.values():
                toks.update(kind_toks)
            for seq in [d.name_tokens] + [a[2] for a in d.aliases]:
                toks.update(seq[i] + seq[i + 1] for i in range(len(seq) - 1))
            for t in toks:
                self.postings.setdefault(t, set()).add(d.id)
                self.postings.setdefault(stem(t), set()).add(d.id)
        self.keys = sorted(self.postings)
        self.exact_names: dict[str, set[str]] = {}
        for d in self.docs:
            for key in [d.name_norm, d.name_norm.replace(" ", "")] + [
                    x for _, an, _ in d.aliases for x in (an, an.replace(" ", ""))]:
                self.exact_names.setdefault(key, set()).add(d.id)

    def _prefix(self, p: str) -> set[str]:
        import bisect
        out = set()
        i = bisect.bisect_left(self.keys, p)
        while i < len(self.keys) and self.keys[i].startswith(p):
            out |= self.postings[self.keys[i]]
            i += 1
        return out

    def candidates(self, plan: Plan) -> set[str]:
        """Recall stage. A superset of every document score_doc can accept for this plan."""
        out = set(self.exact_names.get(plan.q, ())) | set(self.exact_names.get(plan.compact, ()))
        if plan.single_char or not plan.words:
            return out | {d.id for d in self.docs if d.name_norm.startswith(plan.q)}
        terms = []
        last_prefix = plan.words[-1].text if plan.words and plan.words[-1].last else None
        for i, w in enumerate(plan.words):
            terms += [w.text, w.stem]
            terms += [p for phrase in w.abbreviations for p in phrase]
            terms += list(w.typos) + list(w.typo_prefixes)
            if i + 1 < len(plan.words):
                terms.append(w.text + plan.words[i + 1].text)
        for t in terms:
            if len(t) >= 2 or t == last_prefix:
                out |= self._prefix(t)
            else:
                out |= self.postings.get(t, set())
        return out

    def search(self, raw: str, pool: set[str] | None = None, full_scan: bool = False) -> list[Hit]:
        plan = plan_query(raw, self.vocab)
        if not plan.q:
            return []
        ids = {d.id for d in self.docs} if full_scan else self.candidates(plan)
        if pool is not None:
            ids &= pool
        hits = [h for h in (score_doc(plan, self.by_id[i]) for i in ids) if h]
        hits.sort(key=sort_key)
        return hits


# Baseline: today's Android ExerciseUiFilters.queryExerciseSearch, ported for measurement only. ---
def _legacy_norm(value: str) -> str:
    return re.sub(r"[^a-z0-9]+", " ", re.sub(r"([a-z])([A-Z])", r"\1 \2", value or "").lower()).strip()


def legacy_android(exercises: list[dict], query: str) -> list[str]:
    q = _legacy_norm(query)
    if not q:
        return [e["id"] for e in exercises]
    words = [w for w in q.split(" ") if len(w) >= 2]
    scored = []
    for ex in exercises:
        name = _legacy_norm(ex["name"])
        aliases = [_legacy_norm(a) for a in ex.get("aliases") or []]
        hay = _legacy_norm(" ".join([ex["name"], " ".join(ex.get("primaryMuscles") or []),
                                     " ".join(ex.get("secondaryMuscles") or []), ex.get("equipment") or "",
                                     ex.get("category") or "", ex.get("movementPattern") or "", ex.get("difficulty") or ""]))
        if name == q: s = 0
        elif q in aliases: s = 1
        elif name.startswith(q): s = 2
        elif q in name: s = 3
        elif any(q in a for a in aliases): s = 3
        elif words and all(w in name for w in words): s = 4
        elif words and any(len(w) >= 3 and any(p.startswith(w) for p in name.split(" ")) for w in words): s = 5
        elif words and all(w in hay for w in words): s = 6
        elif any(len(w) >= 3 and w in hay for w in words): s = 7
        else: continue
        scored.append((s, ex["name"], ex["id"]))
    scored.sort(key=lambda r: (r[0], r[1]))
    return [r[2] for r in scored]


def legacy_web(exercises: list[dict], query: str) -> list[str]:
    q = _legacy_norm(query)
    if not q:
        return [e["id"] for e in exercises]
    words = [w for w in q.split(" ") if len(w) >= 2]
    scored = []
    for ex in exercises:
        name = _legacy_norm(ex["name"])
        aliases = _legacy_norm(" ".join(ex.get("aliases") or []))
        hay = _legacy_norm(" ".join([ex["name"], " ".join(ex.get("primaryMuscles") or []),
                                     " ".join(ex.get("secondaryMuscles") or []), ex.get("equipment") or "",
                                     ex.get("category") or "", ex.get("movementPattern") or "", ex.get("difficulty") or ""]))
        if name == q: s = 0
        elif name.startswith(q): s = 1
        elif q in name or q in aliases: s = 2
        elif words and all(w in name for w in words): s = 3
        elif any(len(w) >= 3 and any(p.startswith(w) for p in name.split(" ")) for w in words): s = 4
        elif words and all(w in hay for w in words): s = 5
        elif any(len(w) >= 3 and w in hay for w in words): s = 6
        else: continue
        scored.append((s, ex["name"].lower(), ex["id"]))
    scored.sort(key=lambda r: (r[0], r[1]))
    return [r[2] for r in scored]
