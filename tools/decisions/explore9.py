"""Compares round 9's wordings on the dev half. usage: python -I tools/decisions/explore9.py"""
import importlib.util, itertools, json, pathlib
H = pathlib.Path(__file__).resolve().parent
s = importlib.util.spec_from_file_location("score", H / "score.py"); m = importlib.util.module_from_spec(s); s.loader.exec_module(m)
doc = json.loads((H.parents[1] / "app/src/debug/assets/decisions/round8.json").read_text(encoding="utf-8")); W = {}
for r in ("round8", "round9"):
    for l in (H / f"{r}.results.jsonl").read_text(encoding="utf-8").splitlines():
        o = json.loads(l)
        if o.get("unit") == "whole" and "p" in o: W.setdefault(o["case"], {}).update(o["p"])
half = lambda name: [(c, W[c["id"]]) for c in doc["cases"] if name in ("all", c["set"])]
P = "person_detail"
gate = lambda c, p, g: p[P] >= g or "@" in c["text"]
SPLIT = ["split_travel", "split_test", "split_start", "split_health", "split_party"]
if __name__ == "__main__":
    dev = half("dev")
    J = lambda t: t[0] / max(1, t[0] + t[1]) - t[2] / max(1, t[2] + t[3])
    def best(name, route, f, gates=(0.28, 0.4, 0.5)):
        t, g, b = max(((t / 100, g, m.tally(dev, route, lambda c, p: f(p) >= t / 100 and gate(c, p, g))) for t in range(20, 96, 5) for g in gates), key=lambda x: J(x[2]))
        print(m.line(f"{name} >={t:.2f} g{g}", b), f" {J(b):.2f}")
    for q in ("event", "alt_event_future", "event_plan", "event_soon", "event_luck", "event_future", "event_date"): best(q[:14], "event", lambda p: p[q])
    best("split any", "event", lambda p: max(p[q] for q in SPLIT))
    print()
    for q in ("gift", "alt_gift_wants", "gift_idea", "gift_wish", "gift_lacks", "gift_taste", "gift_buy"): best(q[:14], "gift", lambda p: p[q])
    print("\npairs, averaged:")
    for route, qs in (("event", ["alt_event_future", "event_plan", "event_soon", "event_luck", "event_future", "event_date"]), ("gift", ["gift", "gift_idea", "gift_wish", "gift_lacks", "gift_taste", "gift_buy"])):
        for a, b in itertools.combinations(qs, 2): best(f"{a[-7:]}+{b[-7:]}", route, lambda p: (p[a] + p[b]) / 2)
    print("\nevents, split scores:")
    for c, p in dev:
        if "event" in c["want"]: print(" ".join(f"{q[6:]} {100 * p[q]:3.0f}" for q in SPLIT), "|", c["text"][:62])
