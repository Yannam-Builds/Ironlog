"""Round-2 simulations.
A) Sets without logged effort: assume RIR 2. A lifter's habitual RIR (unknown, 0-4) only
   shifts the level, not the trend; per-set scatter (sd 1 rep) widens the noise.
B) Load prescription for 8 reps at RIR 2: tracker vs last raw e1RM vs double progression.
   Score: |achieved RIR - 2| from the lifter's true strength and day-to-day form."""
import math, random, statistics as st

DAY, WALK = 0.035, 0.06
def wd(w, r):
    if r <= 1: return w
    return w * (1 + (r - 1) ** 0.85 / max(0.5, -2.55 + 4.58 * math.log(w)))
def inv(one_rm, rtf):
    lo, hi = 0.2 * one_rm, one_rm
    for _ in range(60):
        mid = (lo + hi) / 2
        if wd(mid, rtf) > one_rm: hi = mid
        else: lo = mid
    return lo
def rtf_at(true_1rm, load):
    # Largest reps-to-failure r with wd(load, r) <= today's 1RM.
    r = 1.0
    while r < 30 and wd(load, r + 0.01) <= true_1rm: r += 0.01
    return r

class KF:
    def __init__(self, rate, obs_sd): self.rate, self.r, self.x, self.p, self.t = rate, obs_sd ** 2, None, None, None
    def step(self, t, y, r=None):
        r = self.r if r is None else r
        if self.x is None: self.x, self.p, self.t = y, r, t; return
        dt = t - self.t; self.t = t; self.x += self.rate * dt; self.p += WALK ** 2 * dt
        k = self.p / (self.p + r); self.x += k * (y - self.x); self.p *= 1 - k
    def now(self, t): return self.x + self.rate * (t - self.t)

def classify(xs, ps, ts, rate, window=84 / 365, z=1.64):
    then = max((i for i, t in enumerate(ts) if t <= ts[-1] - window), default=None)
    if then is None or len(ts) - 1 - then < 4: return "insufficient"
    d = xs[-1] - xs[then]; sd = math.sqrt(ps[-1] + ps[then]); e = rate * (ts[-1] - ts[then])
    if d + z * sd < 0: return "regressing"
    if d - e + z * sd < 0: return "stalled"
    if d - z * sd > 0: return "progressing"
    return "unclear"

def part_a(rng, N=2000):
    out = {}
    for scen in ("progress", "stall"):
        for mode, obs_sd in (("effort logged", 0.045), ("effort not logged", 0.065)):
            alarms = det = 0
            for _ in range(N):
                habit = rng.uniform(0, 4); t = 0.0; x = math.log(100); k = KF(0.10, obs_sd); xs = []; ps = []; ts = []
                while t < 24 / 52:
                    dt = rng.choice([2, 3, 4]) / 365; t += dt
                    rate = 0.10 if (scen == "progress" or t < 12 / 52) else 0.0
                    x += rate * dt + rng.gauss(0, WALK * math.sqrt(dt))
                    today = x + rng.gauss(0, DAY)
                    if mode == "effort logged":
                        y = today + rng.gauss(0, 0.033)          # ~1 rep RIR misjudgement
                    else:
                        true_rir = max(0.0, habit + rng.gauss(0, 1.0))
                        reps = 8.0; load = inv(math.exp(today), reps + true_rir)
                        y = math.log(wd(load, reps + 2.0))       # app assumes RIR 2
                    k.step(t, y); xs.append(k.x); ps.append(k.p); ts.append(t)
                c = classify(xs, ps, ts, 0.10)
                if scen == "progress" and c in ("stalled", "regressing"): alarms += 1
                if scen == "stall" and c in ("stalled", "regressing"): det += 1
            out[(scen, mode)] = (alarms if scen == "progress" else det) / N
    return out

def part_b(rng, N=600, sessions=36):
    res = {m: [] for m in ("tracker", "last raw e1RM", "double progression")}
    for _ in range(N):
        x = math.log(rng.uniform(60, 160)); t = 0.0
        k = KF(0.10, 0.045); last_e1rm = math.exp(x); dp_load = inv(math.exp(x), 10)
        for s in range(sessions):
            dt = rng.choice([2, 3, 4]) / 365; t += dt
            x += 0.10 * dt + rng.gauss(0, WALK * math.sqrt(dt))
            today = math.exp(x + rng.gauss(0, DAY))
            if s >= 3:
                loads = {"tracker": inv(math.exp(k.now(t)), 10), "last raw e1RM": inv(last_e1rm, 10), "double progression": dp_load}
                for m, load in loads.items():
                    res[m].append(abs(rtf_at(today, load) - 8 - 2))
            # The lifter performs the tracker's set (any method's set gives one observation).
            load = inv(math.exp(k.now(t)) if k.x is not None else last_e1rm, 10)
            rtf = rtf_at(today, load); reps = max(1.0, math.floor(rtf - 2)); reported_rir = rtf - reps + rng.gauss(0, 1.0)
            obs = wd(load, reps + max(0.0, reported_rir)); last_e1rm = obs
            k.step(t, math.log(obs))
            # Double progression: +2.5 kg when 8 reps were achieved at RIR >= 2, else hold.
            if rtf_at(today, dp_load) >= 10: dp_load += 2.5
    return {m: (round(st.mean(v), 2), round(sum(1 for e in v if e <= 1.0) / len(v), 3)) for m, v in res.items()}

rng = random.Random(3)
print("A: alarms on progressing / detected stalls", part_a(rng))
print("B: mean |RIR error| and share within 1 rep", part_b(rng))
