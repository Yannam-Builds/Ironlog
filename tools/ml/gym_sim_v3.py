"""Round-3: fixing slow reaction to sharp changes and best-set bias, found in phone QA.
v1: session observation = best set; plain Kalman (level walk 0.06/sqrt(yr)).
v2: session observation = median of sets; two-sided CUSUM on standardised innovations;
    when it fires, inflate the level variance so the filter re-anchors (adaptive Kalman).
Scenarios mimic the phone seeder: 3 working sets, logged RIR off by ~0.8 rep, form sd 3.5%."""
import math, random, statistics as st

DAY, WALK, OBS = 0.035, 0.06, 0.045
def run(obs, rate, adaptive, k0=0.5, h=4.0, jump_sd=0.06):
    x = p = last = None; sp = sn = 0.0; xs = []; ps = []; ts = []
    for t, y in obs:
        if x is None: x, p, last = y, OBS ** 2, t
        else:
            dt = t - last; last = t; x += rate * dt; p += WALK ** 2 * dt
            z = (y - x) / math.sqrt(p + OBS ** 2)
            if adaptive:
                sp = max(0.0, sp + z - k0); sn = min(0.0, sn + z + k0)
                if sp > h or sn < -h: p += jump_sd ** 2; sp = sn = 0.0
            k = p / (p + OBS ** 2); x += k * (y - x); p *= 1 - k
        xs.append(x); ps.append(p); ts.append(t)
    return xs, ps, ts
def classify(xs, ps, ts, rate, window=84 / 365, z=1.64):
    then = max((i for i, t in enumerate(ts) if t <= ts[-1] - window), default=None)
    if then is None or len(ts) - 1 - then < 4: return "insufficient"
    d = xs[-1] - xs[then]; sd = math.sqrt(ps[-1] + ps[then]); e = rate * (ts[-1] - ts[then])
    if d + z * sd < 0: return "regressing"
    if d - e + z * sd < 0: return "stalled"
    if d - z * sd > 0: return "progressing"
    return "unclear"
def simulate(rng, scen, weeks=16, per_week=2):
    t = 0.0; x = math.log(150); out = []
    for s in range(weeks * per_week):
        dt = (7 / per_week) / 365; t += dt
        wk = t * 52
        rate = 0.07
        if scen == "stall" and wk > 6: rate = 0.0
        if scen == "regress" and wk > 8: rate = -0.52      # -1%/week, like the phone seeder
        if scen == "drop" and wk > 10 and wk - 7 / 365 * 52 <= 10: x -= 0.08  # sudden 8% loss
        x += rate * dt + rng.gauss(0, WALK * math.sqrt(dt))
        form = x + rng.gauss(0, DAY)
        sets = [form - 0.01 * i + rng.gauss(0, 0.8 / 30) for i in range(3)]  # per-set RIR error
        out.append((t, x, max(sets), st.median(sets)))
    return out
rng = random.Random(5); N = 1500
for scen in ("progress", "stall", "regress", "drop"):
    res = {}
    for name, use_median, adaptive in (("v1 best+plain", False, False), ("v2 median+adaptive", True, True), ("median only", True, False), ("adaptive only", False, True)):
        errs = []; cls = {}
        for _ in range(N):
            o = simulate(random.Random(rng.random()), scen)
            series = [(t, med if use_median else best) for t, _, best, med in o]
            xs, ps, ts = run(series, 0.07, adaptive)
            errs.append(xs[-1] - o[-1][1]); c = classify(xs, ps, ts, 0.07); cls[c] = cls.get(c, 0) + 1
        alarm = (cls.get("stalled", 0) + cls.get("regressing", 0)) / N
        res[name] = f"bias {st.mean(errs):+.3f} MAE {st.mean(abs(e) for e in errs):.3f} stall/regress {alarm:.2f} regress {cls.get('regressing',0)/N:.2f}"
    print(scen); [print("  ", k, v) for k, v in res.items()]
