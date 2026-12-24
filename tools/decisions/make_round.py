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


# Round 9: wordings for the two weak routes, judged against the same entries and answers. Round 8
# showed that a question listing examples finds little beyond those examples.
ROUND9 = [
    ["event_plan", "Does another person have a plan or appointment coming up?",
     "Yes, someone else has something coming up", "No, nobody else has anything coming up"],
    ["event_soon", "Will something happen soon in another person's life?",
     "Yes, something is about to happen for someone else", "No, nothing is about to happen for anyone else"],
    ["event_luck", "Is there an upcoming day when the writer could wish someone else good luck or ask how it went?",
     "Yes, someone else has a day like that ahead", "No, nobody else has a day like that ahead"],
    ["event_future", "Does this say what someone else is going to do on a future date?",
     "Yes, someone else will do something at a later date", "No, nothing about someone else's future"],
    ["event_date", "Is a future date or time given for something another person is doing?",
     "Yes, it gives a time for another person's plan", "No, there is no time for another person's plan"],
    # "Event" split into narrow routes (owner's idea): one kind each, counted as an event if any says yes.
    ["split_travel", "Is another person going on a trip or moving away soon?",
     "Yes, someone else is about to travel or move", "No, nobody else is about to travel or move"],
    ["split_test", "Does another person have an exam, interview or competition coming up?",
     "Yes, someone else will be tested soon", "No, nobody else will be tested soon"],
    ["split_start", "Is another person about to start a new job, school or stage of life?",
     "Yes, something new starts soon for someone else", "No, nothing new starts soon for anyone else"],
    ["split_health", "Does another person have an operation or medical appointment coming up?",
     "Yes, someone else has one ahead", "No, nobody else has one ahead"],
    ["split_party", "Is there an upcoming celebration, show or gathering for another person?",
     "Yes, someone else has one coming up", "No, there is none coming up for anyone else"],
    ["gift_idea", "Could the writer get a present idea for someone from this?",
     "Yes, it points to a present someone would like", "No, it points to no present for anyone"],
    ["gift_wish", "Does another person wish for something or admire a thing?",
     "Yes, someone else wishes for or admires something", "No, nobody else wishes for or admires anything"],
    ["gift_lacks", "Does another person lack something, or own a broken or worn-out thing?",
     "Yes, someone else needs a new one", "No, nobody else needs a new one"],
    ["gift_taste", "Does this say what another person enjoys or is interested in?",
     "Yes, it says what someone else enjoys", "No, nothing about what someone else enjoys"],
    ["gift_buy", "Would buying something make another person in this entry happy?",
     "Yes, there is a thing they would like to have", "No, there is no such thing here"],
]


if __name__ == "__main__":
    HERE9 = HERE / "round9.json"  # pushed to the phone, not built in
    doc9 = {"round": "round9", "questions": ROUND9, "cases": [{**c, "tag": "all"} for c in cases()]}
    HERE9.write_text(json.dumps(doc9, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    out = HERE.parents[1] / "app/src/debug/assets/decisions/round8.json"
    doc = {"round": "round8", "questions": QUESTIONS, "cases": list(cases())}
    out.write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    print(out.name, len(doc["cases"]), "cases,", len(QUESTIONS), "questions")
