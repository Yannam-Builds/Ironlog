"""Stream the OpenPowerlifting CSV (CC0) into a compact per-lift series table.

Keeps raw (unequipped) full-power and single-lift entries with a valid placing,
a positive best lift and a bodyweight. Output: opl_series.csv.gz with
lifter, sex, date, age, bodyweight, lift (S/B/D), kg.
"""
import sys, pandas as pd

src, out = sys.argv[1], sys.argv[2]
cols = ["Name", "Sex", "Equipment", "Age", "BodyweightKg", "Best3SquatKg",
        "Best3BenchKg", "Best3DeadliftKg", "Date", "Place"]
parts = []
for chunk in pd.read_csv(src, usecols=cols, chunksize=250_000, low_memory=False,
                         dtype={"Name": "string", "Sex": "category", "Equipment": "category", "Place": "string"}):
    c = chunk[(chunk["Equipment"] == "Raw") & chunk["BodyweightKg"].gt(30) &
              ~chunk["Place"].isin(["DQ", "DD", "NS"])]
    for col, lift in (("Best3SquatKg", "S"), ("Best3BenchKg", "B"), ("Best3DeadliftKg", "D")):
        v = c[c[col].gt(0)]
        parts.append(pd.DataFrame({"lifter": v["Name"], "sex": v["Sex"].astype(str), "date": v["Date"],
                                   "age": v["Age"], "bw": v["BodyweightKg"], "lift": lift, "kg": v[col]}))
df = pd.concat(parts, ignore_index=True)
df.to_csv(out, index=False, compression="gzip")
print("rows", len(df), "lifters", df["lifter"].nunique())
