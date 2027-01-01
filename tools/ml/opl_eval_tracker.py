"""Tune the tracker on training lifters, then score it once on held-out lifters.
Task: predict each lifter's last meet from all earlier meets (series of 4+ meets)."""
import json, sys, zlib, itertools
import numpy as np, pandas as pd
sys.path.insert(0, sys.argv[3])
from strength_tracker import Tracker

df = pd.read_csv(sys.argv[1], dtype={"lifter": "string", "lift": "category"})
pri = json.load(open(sys.argv[2]))
df["date"] = pd.to_datetime(df["date"], errors="coerce"); df = df.dropna(subset=["date"])
df["fold"] = df["lifter"].map(lambda n: zlib.crc32(str(n).encode()) % 5)
df = df[df["fold"].isin([0, 1])]   # 0 = test (same split as the prior fit), 1 = tuning (training lifters)
df = df.groupby(["fold", "lifter", "lift", "date"], observed=True).agg(kg=("kg", "max"), bw=("bw", "mean")).reset_index().sort_values(["lifter", "lift", "date"])
first = df.groupby("lifter")["date"].transform("min"); df["exp"] = (df["date"] - first).dt.days / 365.25
edges = pri["experience_edges_years"]; rse = pri["relative_strength_edges"]
def prior_rate(lift, rs, exp):
    e = int(np.searchsorted(edges, exp, side="right") - 1); b = int(np.searchsorted(rse[lift], rs, side="right"))
    return pri["annual_log_gain"].get(f"{lift}|{b}|{e}", pri["annual_log_gain_by_lift"][lift])
series = {0: [], 1: []}
for (fold, lifter, lift), g in df.groupby(["fold", "lifter", "lift"], observed=True):
    if len(g) < 4: continue
    t = ((g["date"] - g["date"].iloc[0]).dt.days / 365.25).values; y = np.log(g["kg"].values)
    if not (0.15 <= t[-1] - t[-2] <= 2.0) or abs(y[-1] - y[-2]) > 0.5: continue
    rates = [prior_rate(lift, k / bw, e) for k, bw, e in zip(g["kg"], g["bw"], g["exp"])]
    series[fold].append((t, y, rates))
def score(fold, fn):
    e = np.array([fn(t, y, r) for t, y, r in series[fold]])
    return {"MAE_log": round(float(np.mean(np.abs(e))), 5), "RMSE_log": round(float(np.sqrt(np.mean(e ** 2))), 5), "bias": round(float(np.mean(e)), 5)}
def kalman_fn(cfg):
    def fn(t, y, r):
        k = Tracker(**cfg)
        for ti, yi, ri in zip(t[:-1], y[:-1], r[:-1]): k.update(ti, yi, ri)
        return y[-1] - k.predict(t[-1], r[-2])[0]
    return fn
grid = [dict(level_walk_sd=a, offset_sd=b, tau_years=c, obs_sd=d)
        for a, b, c, d in itertools.product([0.06, 0.09, 0.12, 0.16], [0.0, 0.02, 0.04], [0.5, 1.5], [0.01, 0.02, 0.03, 0.045])]
tuned = sorted(((score(1, kalman_fn(c))["MAE_log"], i) for i, c in enumerate(grid)))[0]
best = grid[tuned[1]]
print("tuning series", len(series[1]), "test series", len(series[0]), "best", best, "tune MAE", tuned[0])
baselines = {
    "flat (last meet)": lambda t, y, r: y[-1] - y[-2],
    "prior only from last meet": lambda t, y, r: y[-1] - (y[-2] + r[-2] * (t[-1] - t[-2])),
    "mean of last 3 + prior": lambda t, y, r: y[-1] - (np.mean(y[-4:-1]) + r[-2] * (t[-1] - np.mean(t[-4:-1]))),
    "last-two slope": lambda t, y, r: y[-1] - (y[-2] + (y[-2] - y[-3]) / max(t[-2] - t[-3], 0.1) * (t[-1] - t[-2])),
    "kalman (tuned, with prior)": kalman_fn(best),
    "kalman (tuned, no prior)": lambda t, y, r: kalman_fn(best)(t, y, [0.0] * len(r)),
}
res = {name: score(0, fn) for name, fn in baselines.items()}
for k, v in res.items(): print(k, v)
json.dump({"tuning_series": len(series[1]), "test_series": len(series[0]), "best_config": best, "test": res}, open(sys.argv[4], "w"), indent=1)
