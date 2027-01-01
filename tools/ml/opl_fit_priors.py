"""Fit strength-progression priors from OpenPowerlifting meet histories and test them
on held-out lifters. Produces a small JSON of priors IronLog ships offline.

Target: annualised log gain between consecutive meets, g = ln(x2/x1) / years.
Keys the app can know: lift, relative strength (kg / bodyweight), years of history.
Sex is evaluated as an upper bound only; IronLog does not ask for it.
"""
import json, sys, zlib
import numpy as np, pandas as pd

src, out_json = sys.argv[1], sys.argv[2]
df = pd.read_csv(src, dtype={"lifter": "string", "sex": "category", "lift": "category"})
df["date"] = pd.to_datetime(df["date"], errors="coerce")
df = df.dropna(subset=["date"])
# One best value per lifter, lift and day (multiple divisions at one meet).
df = df.groupby(["lifter", "lift", "date"], observed=True).agg(kg=("kg", "max"), bw=("bw", "mean"), sex=("sex", "first")).reset_index()
df = df.sort_values(["lifter", "lift", "date"])
first = df.groupby("lifter")["date"].transform("min")
df["exp_years"] = (df["date"] - first).dt.days / 365.25
g = df.groupby(["lifter", "lift"], observed=True)
df["kg2"] = g["kg"].shift(-1)
df["date2"] = g["date"].shift(-1)
pairs = df.dropna(subset=["kg2"]).copy()
pairs["dt"] = (pairs["date2"] - pairs["date"]).dt.days / 365.25
pairs = pairs[(pairs["dt"] >= 0.15) & (pairs["dt"] <= 2.0)]
pairs["dlog"] = np.log(pairs["kg2"] / pairs["kg"])
pairs = pairs[pairs["dlog"].abs() < 0.5]          # data-entry errors and injuries
pairs["rs"] = pairs["kg"] / pairs["bw"]
pairs["rate"] = pairs["dlog"] / pairs["dt"]
pairs["test"] = pairs["lifter"].map(lambda n: zlib.crc32(str(n).encode()) % 5 == 0)
print("pairs", len(pairs), "test", int(pairs["test"].sum()))

EXP_EDGES = [0.0, 1.0, 2.0, 4.0]
def exp_bucket(x): return np.searchsorted(EXP_EDGES, x, side="right") - 1
pairs["exp_b"] = exp_bucket(pairs["exp_years"].values)
train = pairs[~pairs["test"]]
rs_edges = {l: list(np.quantile(train.loc[train["lift"] == l, "rs"], np.linspace(0, 1, 11))[1:-1]) for l in ["S", "B", "D"]}
def rs_bucket(row_lift, rs): return np.searchsorted(rs_edges[row_lift], rs, side="right")
for d in (pairs,):
    d["rs_b"] = [rs_bucket(l, r) for l, r in zip(d["lift"], d["rs"])]
train = pairs[~pairs["test"]]; test = pairs[pairs["test"]]

def robust_rate(d):
    # Median of annualised gains, weighted toward longer gaps (less noise per year).
    return float(np.median(d["rate"]))

def fit(keys, min_n=200, parent=None):
    table = {}
    for k, grp in train.groupby(keys, observed=True):
        k = k if isinstance(k, tuple) else (k,)
        n = len(grp); est = robust_rate(grp)
        if parent is not None:
            p = parent(k)
            w = n / (n + min_n)                 # empirical-Bayes style shrinkage to the parent
            est = w * est + (1 - w) * p
        table[k] = est
    return table

lift_tab = fit(["lift"])
lift_exp = fit(["lift", "exp_b"], parent=lambda k: lift_tab[(k[0],)])
lift_rs = fit(["lift", "rs_b"], parent=lambda k: lift_tab[(k[0],)])
lift_rs_exp = fit(["lift", "rs_b", "exp_b"], parent=lambda k: lift_rs[(k[0], k[1])])
lift_sex_rs_exp = fit(["lift", "sex", "rs_b", "exp_b"], parent=lambda k: lift_rs_exp.get((k[0], k[2], k[3]), lift_tab[(k[0],)]))

def evaluate(name, pred_rate):
    r = np.array([pred_rate(row) for row in test.itertuples()])
    err = test["dlog"].values - r * test["dt"].values
    return {"model": name, "MAE_log": float(np.mean(np.abs(err))), "RMSE_log": float(np.sqrt(np.mean(err ** 2))),
            "bias": float(np.mean(err))}

results = [
    evaluate("flat (no change)", lambda r: 0.0),
    evaluate("lift only", lambda r: lift_tab[(r.lift,)]),
    evaluate("lift x experience", lambda r: lift_exp.get((r.lift, r.exp_b), lift_tab[(r.lift,)])),
    evaluate("lift x relative strength", lambda r: lift_rs.get((r.lift, r.rs_b), lift_tab[(r.lift,)])),
    evaluate("lift x rel. strength x experience", lambda r: lift_rs_exp.get((r.lift, r.rs_b, r.exp_b), lift_tab[(r.lift,)])),
    evaluate("+ sex (upper bound, not used)", lambda r: lift_sex_rs_exp.get((r.lift, r.sex, r.rs_b, r.exp_b), lift_tab[(r.lift,)])),
]
for res in results: print(res)

# Random-walk noise for the tracker: Var(residual) = 2*sm^2 + sw^2 * dt, fitted on train.
resid = train["dlog"].values - np.array([lift_rs_exp.get((l, b, e), lift_tab[(l,)]) for l, b, e in zip(train["lift"], train["rs_b"], train["exp_b"])]) * train["dt"].values
X = np.vstack([np.ones(len(train)), train["dt"].values]).T
coef, *_ = np.linalg.lstsq(X, resid ** 2, rcond=None)
meet_noise_sd = float(np.sqrt(max(coef[0], 1e-6) / 2)); walk_sd_per_sqrt_year = float(np.sqrt(max(coef[1], 1e-6)))
print("meet noise sd", meet_noise_sd, "walk sd per sqrt(year)", walk_sd_per_sqrt_year)

# Spread of individual rates per cell, for the drift prior's uncertainty.
spread = train.groupby(["lift", "rs_b", "exp_b"], observed=True)["rate"].agg(lambda s: float(1.4826 * np.median(np.abs(s - np.median(s))))).to_dict()
out = {
    "source": "OpenPowerlifting (CC0), raw equipment, consecutive meets 0.15-2 years apart",
    "snapshot": "2026-11-21", "train_pairs": int(len(train)), "test_pairs": int(len(test)),
    "experience_edges_years": EXP_EDGES, "relative_strength_edges": rs_edges,
    "annual_log_gain": {f"{l}|{b}|{e}": round(v, 5) for (l, b, e), v in lift_rs_exp.items()},
    "annual_log_gain_by_experience": {f"{l}|{e}": round(v, 5) for (l, e), v in lift_exp.items()},
    "annual_log_gain_by_lift": {l[0]: round(v, 5) for l, v in lift_tab.items()},
    "annual_rate_spread": {f"{l}|{b}|{e}": round(v, 5) for (l, b, e), v in spread.items()},
    "random_walk_sd_per_sqrt_year": round(walk_sd_per_sqrt_year, 5), "meet_noise_sd": round(meet_noise_sd, 5),
    "held_out": results,
}
json.dump(out, open(out_json, "w"), indent=1)
