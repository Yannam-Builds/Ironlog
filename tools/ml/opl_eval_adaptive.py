"""Held-out check that the adaptive (CUSUM re-anchoring) tracker does not hurt meet prediction."""
import json, sys, zlib, math
import numpy as np, pandas as pd
df = pd.read_csv(sys.argv[1], dtype={"lifter": "string", "lift": "category"}); pri = json.load(open(sys.argv[2]))
df["date"] = pd.to_datetime(df["date"], errors="coerce"); df = df.dropna(subset=["date"])
df = df[df["lifter"].map(lambda n: zlib.crc32(str(n).encode()) % 5 == 0)]
df = df.groupby(["lifter", "lift", "date"], observed=True).agg(kg=("kg", "max"), bw=("bw", "mean")).reset_index().sort_values(["lifter", "lift", "date"])
first = df.groupby("lifter")["date"].transform("min"); df["exp"] = (df["date"] - first).dt.days / 365.25
edges = pri["experience_edges_years"]; rse = pri["relative_strength_edges"]
def prior(l, rs, e):
    e = int(np.searchsorted(edges, e, side="right") - 1); b = int(np.searchsorted(rse[l], rs, side="right"))
    return pri["annual_log_gain"].get(f"{l}|{b}|{e}", pri["annual_log_gain_by_lift"][l])
def track(t, y, r, adaptive, walk=0.06, obs=0.02, k0=0.5, h=4.0, jump=0.06):
    x = p = None; sp = sn = 0.0
    for i in range(len(t)):
        if x is None: x, p = y[i], obs ** 2; continue
        dt = t[i] - t[i - 1]; x += r[i - 1] * dt; p += walk ** 2 * dt
        z = (y[i] - x) / math.sqrt(p + obs ** 2)
        if adaptive:
            sp = max(0.0, sp + z - k0); sn = min(0.0, sn + z + k0)
            if sp > h or sn < -h: p += jump ** 2; sp = sn = 0.0
        k = p / (p + obs ** 2); x += k * (y[i] - x); p *= 1 - k
    return x
e_plain, e_adapt, e_flat = [], [], []
for (lifter, lift), g in df.groupby(["lifter", "lift"], observed=True):
    if len(g) < 4: continue
    t = ((g["date"] - g["date"].iloc[0]).dt.days / 365.25).values; y = np.log(g["kg"].values)
    if not (0.15 <= t[-1] - t[-2] <= 2.0) or abs(y[-1] - y[-2]) > 0.5: continue
    r = [prior(lift, k / bw, e) for k, bw, e in zip(g["kg"], g["bw"], g["exp"])]
    for adaptive, store in ((False, e_plain), (True, e_adapt)):
        x = track(t[:-1], y[:-1], r[:-1], adaptive)
        store.append(y[-1] - (x + r[-2] * (t[-1] - t[-2])))
    e_flat.append(y[-1] - y[-2])
for name, e in (("flat", e_flat), ("tracker", e_plain), ("adaptive tracker", e_adapt)):
    e = np.array(e); print(name, "MAE", round(float(np.mean(np.abs(e))), 5), "RMSE", round(float(np.sqrt(np.mean(e ** 2))), 5), "n", len(e))
