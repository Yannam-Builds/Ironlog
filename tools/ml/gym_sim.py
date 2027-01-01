"""Synthetic gym lifters: does the tracker classify trends and estimate 1RM better than the
current rule (last 3 of up to 6 sessions)? Observation noise 0.045 in log e1RM: day-to-day
performance (~0.035, fitted on OpenPowerlifting) plus a one-rep RIR misjudgement (~0.033)."""
import math, random, statistics as st

OBS, WALK = 0.045, 0.06          # per observation; per sqrt(year)
def simulate(rng, scenario, prior=0.10, weeks=12):
    t, x, out = 0.0, math.log(100.0), []
    while t < weeks / 52:
        dt = rng.choice([2, 3, 4]) / 365
        rate = prior
        if scenario == "stall" and t > 6 / 52: rate = 0.0
        if scenario == "regress" and t > 6 / 52: rate = -0.25
        x += rate * dt + rng.gauss(0, WALK * math.sqrt(dt)); t += dt
        out.append((t, x, x + rng.gauss(0, OBS)))
    return out

def tracker(obs, prior, window_days=42, z=1.28):
    xs, ps, ts = [], [], []
    x = p = last = None
    for t, _, y in obs:
        if x is None: x, p, last = y, OBS ** 2, t
        else:
            dt = t - last; last = t
            x += prior * dt; p += WALK ** 2 * dt
            k = p / (p + OBS ** 2); x += k * (y - x); p *= (1 - k)
        xs.append(x); ps.append(p); ts.append(t)
    then = max((i for i, t in enumerate(ts) if t <= ts[-1] - window_days / 365), default=None)
    if then is None or len(obs) < 6: return "insufficient", xs[-1]
    d = xs[-1] - xs[then]; sd = math.sqrt(ps[-1] + ps[then])
    if d + z * sd < 0: return "regressing", xs[-1]
    if d - z * sd > 0: return "progressing", xs[-1]
    return "unclear", xs[-1]

def rule(obs):
    v = [math.exp(y) for _, _, y in obs][-6:]
    lt2 = v[-2:]; prior_best = max(v[:-2])
    if all(a < prior_best * 0.97 for a in lt2): return "regressing"
    before = max(v[:-3])
    if all(a <= before * 1.005 for a in v[-3:]): return "stalled"
    return "progressing" if v[-1] >= v[0] * 1.01 else "stalled"

rng = random.Random(7); N = 3000
for scen in ["progress", "stall", "regress"]:
    tr, ru, e_tr, e_raw = {}, {}, [], []
    for _ in range(N):
        o = simulate(rng, scen)
        c, est = tracker(o, 0.10); tr[c] = tr.get(c, 0) + 1
        r = rule(o); ru[r] = ru.get(r, 0) + 1
        e_tr.append(abs(est - o[-1][1])); e_raw.append(abs(o[-1][2] - o[-1][1]))
    print(scen, "tracker", {k: round(v / N, 3) for k, v in sorted(tr.items())}, "rule", {k: round(v / N, 3) for k, v in sorted(ru.items())},
          "1RM err tracker %.4f raw %.4f" % (st.mean(e_tr), st.mean(e_raw)))
