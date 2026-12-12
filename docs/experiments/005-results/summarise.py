"""Compares compare_modes.py outputs. Usage: python3 -I summarise.py <dir> <label>..."""
import json, sys, statistics as st

d, labels = sys.argv[1], sys.argv[2:]
rows = {l: [json.loads(x) for x in open(f"{d}/{l}.jsonl")] for l in labels}
print(f"{'config':<28}{'searches':>9}{'errors':>7}{'with offer':>11}{'median offers':>14}{'median best walk m':>19}{'median best match %':>20}")
for l, rs in rows.items():
    ok = [r for r in rs if "error" not in r]
    found = [r for r in ok if r["offers"] > 0]
    print(f"{l:<28}{len(rs):>9}{len(rs)-len(ok):>7}{len(found)/len(ok)*100:>10.1f}%{st.median(r['offers'] for r in ok):>14}"
          f"{st.median(r['best']['walk'] for r in found):>19.0f}{st.median(r['best']['match'] for r in found):>20.0f}")
    rej = {}
    for r in ok:
        for k, v in r["rejections"].items():
            rej[k] = rej.get(k, 0) + v
    total = sum(rej.values()) or 1
    print("   rejections:", {k: f"{v/total*100:.0f}%" for k, v in sorted(rej.items(), key=lambda kv: -kv[1])})
if len(labels) >= 2:
    a, b = rows[labels[0]], rows[labels[-1]]
    same = sum(1 for x, y in zip(a, b) if x.get("best") and y.get("best") and x["best"]["trip"] == y["best"]["trip"])
    both = sum(1 for x, y in zip(a, b) if x.get("best") and y.get("best"))
    print(f"best offer is the same trip in {labels[0]} and {labels[-1]}: {same}/{both}")
