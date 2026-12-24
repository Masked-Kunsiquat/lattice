"""Scores a Decisions lab round from its raw probabilities.

usage: python -I tools/decisions/score.py round8 [--set dev|test|all] [--misses]
It shows the dev half by default. Tune only on dev; look at test once, with the final choice.
Needs app/src/debug/assets/decisions/<round>.json and tools/decisions/<round>.results.jsonl.
"""
import argparse, json, math, pathlib, statistics

HERE = pathlib.Path(__file__).resolve().parent
PERSON = "person_detail"
# Round 7's recommendation, frozen before round 8 ran.
THRESHOLDS = {PERSON: 0.5, "birthday": 0.5, "event": 0.5, "gift": 0.6, "keep_in_touch": 0.6}
MAYBE = {"gift": 0.4}
ALT = {"birthday": "alt_birthday_other", "event": "alt_event_future", "gift": "alt_gift_wants", "keep_in_touch": "alt_keep_misses"}


def wilson(k, n):
    """The 95% range of a share k of n."""
    if n == 0:
        return "   -          "
    z, p = 1.96, k / n
    mid, half = (p + z * z / (2 * n)) / (1 + z * z / n), z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / (1 + z * z / n)
    return f"{100 * p:3.0f}% ({100 * max(0, mid - half):.0f}-{100 * min(1, mid + half):.0f})"


def gated(p, text, gate):
    if gate == "none":
        return True
    if gate == "person":
        return p[PERSON] >= THRESHOLDS[PERSON] or "@" in text
    return p["alt_person_mentioned"] >= 0.5 or "@" in text


def verdict(p, text, cut=THRESHOLDS, gate="person", source=None):
    source = source or {}
    return {r for r, t in cut.items() if p[source.get(r, r)] >= t and (r == PERSON or gated(p, text, gate))}


def tally(rows, route, decide):
    """Hits, misses, false alarms and correct noes; an "either way" entry counts for neither."""
    tp = fn = fp = tn = 0
    for c, p in rows:
        got = decide(c, p)
        if route in c["want"]:
            tp, fn = (tp + 1, fn) if got else (tp, fn + 1)
        elif route not in c["ok"]:
            fp, tn = (fp + 1, tn) if got else (fp, tn + 1)
    return tp, fn, fp, tn


def line(name, t):
    tp, fn, fp, tn = t
    return f"  {name:24} found {tp:3}/{tp + fn:<3} {wilson(tp, tp + fn):14}  false alarms {fp:3}/{fp + tn:<3} {wilson(fp, fp + tn):14}"


def main():
    a = argparse.ArgumentParser()
    a.add_argument("round"); a.add_argument("--set", default="dev", choices=["dev", "test", "all"]); a.add_argument("--misses", action="store_true")
    a = a.parse_args()
    doc = json.loads((HERE.parents[1] / f"app/src/debug/assets/decisions/{a.round}.json").read_text(encoding="utf-8"))
    whole, parts, ms, errors, end = {}, {}, [], 0, None
    for raw in (HERE / f"{a.round}.results.jsonl").read_text(encoding="utf-8").splitlines():
        o = json.loads(raw)
        end = o if "end" in o else end
        errors += "error" in o and "case" in o
        if "p" in o:
            ms.append(o["ms"])
            if o["unit"] == "whole":
                whole.setdefault(o["case"], {}).update(o["p"])
            else:
                parts.setdefault(o["case"], []).append(o["p"])
    asked = {q[0] for q in doc["questions"]}
    rows = [(c, whole[c["id"]]) for c in doc["cases"] if a.set in ("all", c["set"]) and set(whole.get(c["id"], {})) == asked]
    wanted = sum(a.set in ("all", c["set"]) for c in doc["cases"])
    print(f"{a.round}, {a.set}: {len(rows)} of {wanted} entries answered, {errors} failed requests, end: {end}")
    print(f"speed: median {statistics.median(ms):.0f} ms a request, slowest {max(ms)} ms\n")

    right = sum(set(c["want"]) <= (g := verdict(p, c["text"])) <= set(c["want"]) | set(c["ok"]) for c, p in rows)
    print(f"Round 7's configuration, whole entry right: {right}/{len(rows)} {wilson(right, len(rows))}")
    for r in THRESHOLDS:
        print(line(r, tally(rows, r, lambda c, p: r in verdict(p, c["text"]))))
    print(line("gift, maybe band too", tally(rows, "gift", lambda c, p: p["gift"] >= MAYBE["gift"] and gated(p, c["text"], "person"))))
    print("\nBy kind of entry (whole entry right):")
    for tag in dict.fromkeys(c["tag"] for c, _ in rows):
        some = [(c, p) for c, p in rows if c["tag"] == tag]
        k = sum(set(c["want"]) <= verdict(p, c["text"]) <= set(c["want"]) | set(c["ok"]) for c, p in some)
        print(f"  {tag:12} {k:3}/{len(some)}")

    print("\nThe gate (birthday, event, gift and keep in touch together):")
    for gate in ("none", "person", "mentioned"):
        t = [0] * 4
        for r in ALT:
            t = [x + y for x, y in zip(t, tally(rows, r, lambda c, p: r in verdict(p, c["text"], gate=gate)))]
        print(line({"none": "no gate", "person": "person detail (now)", "mentioned": "someone is mentioned"}[gate], t))
    print("\nThe other wordings, same thresholds and gate:")
    for r, alt in ALT.items():
        print(line(f"{r}, other", tally(rows, r, lambda c, p: r in verdict(p, c["text"], source={r: alt}))))
    if a.set != "test":
        print("\nEach question's own best threshold (found minus false alarms; only for choosing on dev):")
        for r in THRESHOLDS:
            for q in filter(None, (r, ALT.get(r))):
                def at(t):
                    tp, fn, fp, tn = tally(rows, r, lambda c, p: p[q] >= t and (r == PERSON or gated(p, c["text"], "person")))
                    return tp / max(1, tp + fn) - fp / max(1, fp + tn)
                best = max((x / 100 for x in range(20, 96, 5)), key=at)
                print(f"  {q:24} {best:.2f}  score {at(best):.2f}")
    longs = [(c, p) for c, p in rows if c["id"] in parts]
    if longs:
        print("\nLong entries: whole, or any one sentence says yes:")
        for r in THRESHOLDS:
            print(line(f"{r}, whole", tally(longs, r, lambda c, p: r in verdict(p, c["text"]))))
            print(line(f"{r}, sentences", tally(longs, r, lambda c, p: any(r in verdict(s, c["text"]) for s in parts[c["id"]]))))
    if a.misses:
        print("\nWrong entries:")
        for c, p in rows:
            got, want, ok = verdict(p, c["text"]), set(c["want"]), set(c["ok"])
            if not want <= got <= want | ok:
                print(f"  {c['id']}: missing {sorted(want - got)} extra {sorted(got - want - ok)}  " + " ".join(f"{r[:6]} {100 * p[r]:.0f}" for r in THRESHOLDS) + f"\n      {c['text'][:110]}")


if __name__ == "__main__":
    main()
