"""Builds a Decisions lab round (cases and questions) as the JSON the app reads.

usage: python -I tools/decisions/make_round.py
Reads round8_cases.txt beside it and writes app/src/debug/assets/decisions/round8.json.
A later round can be pushed to the phone instead of built in: see run_round.sh.
"""
import collections, json, pathlib

HERE = pathlib.Path(__file__).resolve().parent
NAMES = {"p": "person_detail", "b": "birthday", "e": "event", "g": "gift", "k": "keep_in_touch"}

# The first five are round 7's, word for word: the configuration under test. The "alt_" ones are
# asked in separate requests, so they cannot change the first five's scores.
QUESTIONS = [
    ["person_detail", "Does this entry state a fact about another person, not only about the writer?",
     "Yes, it says something about another person", "No, only about the writer or what happened"],
    ["birthday", "Does this mention a birthday or anniversary for someone?",
     "Yes, it names a birthday or anniversary that matters to someone", "No birthday or anniversary for anyone"],
    ["event", "Does this mention an upcoming event for someone else, like a wedding, a move, a trip or a baby due?",
     "Yes, it names an event coming up for someone else", "No event coming up for anyone else"],
    ["gift", "Does this entry hint at a gift idea for another person?",
     "Yes, it says what someone wants, loves or would like to try", "No, nothing someone would like to receive"],
    ["keep_in_touch", "Does the writer miss someone, or say they haven't seen or talked to someone in a while?",
     "Yes, the writer misses someone or hasn't seen them lately", "No, nobody is missed"],
    ["alt_person_mentioned", "Is someone other than the writer mentioned in this entry?",
     "Yes, it mentions another person", "No, it is only about the writer"],
    ["alt_birthday_other", "Is it someone else's birthday or anniversary?",
     "Yes, a birthday or anniversary of another person", "No, nobody else's birthday or anniversary"],
    ["alt_event_future", "Is something planned or coming up for someone other than the writer?",
     "Yes, another person has something coming up", "No, nothing is coming up for another person"],
    ["alt_gift_wants", "Does another person want, need or love a particular thing?",
     "Yes, another person would be glad to have it", "No, no other person wants or needs a thing"],
    ["alt_keep_misses", "Does the writer miss another person?",
     "Yes, the writer misses a person", "No, the writer does not miss anyone"],
]


def cases():
    seen = collections.Counter()
    for line in (HERE / "round8_cases.txt").read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        tag, want, ok, text = line.split("|", 3)
        seen[tag] += 1
        yield {
            "id": f"{tag}-{seen[tag]:02d}", "tag": tag, "set": "dev" if seen[tag] % 2 else "test",
            "want": [NAMES[c] for c in want.split(",") if c != "-"],
            "ok": [NAMES[c] for c in ok.split(",") if c != "-"], "text": text,
        }


if __name__ == "__main__":
    out = HERE.parents[1] / "app/src/debug/assets/decisions/round8.json"
    doc = {"round": "round8", "questions": QUESTIONS, "cases": list(cases())}
    out.write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    print(out.name, len(doc["cases"]), "cases,", len(QUESTIONS), "questions")
