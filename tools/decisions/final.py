"""The configuration chosen on dev after round 9, checked on test. usage: python -I tools/decisions/final.py dev|test"""
import importlib.util, pathlib, sys
s = importlib.util.spec_from_file_location("x", pathlib.Path(__file__).with_name("explore9.py")); x = importlib.util.module_from_spec(s); s.loader.exec_module(x)
m, P, GATE = x.m, x.P, 0.28
# Chosen on dev only, 2026-12-24, before test was looked at with it.
FINAL = {
    P: lambda p: p[P] >= 0.5,
    "birthday": lambda p: p["birthday"] >= 0.55,
    "event": lambda p: (p["alt_event_future"] + p["event_date"]) / 2 >= 0.40,
    "gift": lambda p: p["gift"] >= 0.60,
    "keep_in_touch": lambda p: p["keep_in_touch"] >= 0.85,
}
def final(c, p): return {r for r, f in FINAL.items() if f(p) and (r == P or x.gate(c, p, GATE))}
def old(c, p): return m.verdict(p, c["text"])
rows = x.half(sys.argv[1])
for name, v in (("round 7", old), ("chosen", final)):
    right = [set(c["want"]) <= v(c, p) <= set(c["want"]) | set(c["ok"]) for c, p in rows]
    print(f"{sys.argv[1]}, {name}: whole entry right {sum(right)}/{len(rows)} {m.wilson(sum(right), len(rows))}")
    for r in FINAL: print(m.line(r, m.tally(rows, r, lambda c, p: r in v(c, p))))
    tags = dict.fromkeys(c["tag"] for c, _ in rows)
    print("  ", ", ".join(f"{t} {sum(ok for ok, (c, _) in zip(right, rows) if c['tag'] == t)}/{sum(c['tag'] == t for c, _ in rows)}" for t in tags))
