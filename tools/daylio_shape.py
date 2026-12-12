#!/usr/bin/env python3
"""
Writes the SHAPE of a Daylio export to a text file, never its contents.

    python -I tools/daylio_shape.py <backup.daylio | export.csv | backup.json> [output.txt]

The report goes to output.txt, or to "<input>.shape.txt" next to the input
when no output path is given.

What it reports:
  - zip member layout (counts per folder and file extension, no file names)
  - for JSON: every key path, the value types seen there, how many values,
    for strings only their length range, for numbers only whether they are
    small codes (distinct count) or timestamps (entries per year)
  - for CSV: column names, row count, non-empty count and max length per column,
    rows per year

  - for a Daylio backup: import checks (activity states, asset types and image
    signatures, masked member paths, date-field conventions, token-like symbols
    in notes), counts only

What it never prints: note text, titles, mood or activity names, any string
value, exact dates or times, or file names inside the archive. Read the output
before sharing it.

It reads the file locally and sends nothing anywhere.
"""
import base64
import contextlib
import csv
import io
import json
import os
import re
import sys
import zipfile
from collections import Counter, defaultdict
from datetime import datetime, timezone

MAX_DEPTH = 64                # deeper JSON is counted, not walked
EPOCH_MS_MIN = 946684800000   # 2000-01-01
EPOCH_MS_MAX = 4102444800000  # 2100-01-01


class Shape:
    def __init__(self):
        self.types = defaultdict(Counter)        # path -> type -> count
        self.str_len = {}                        # path -> [min, max]
        self.num_distinct = defaultdict(set)     # path -> distinct small ints (capped)
        self.num_range_kind = defaultdict(Counter)
        self.years = defaultdict(Counter)        # path -> year -> count
        self.list_len = {}                       # path -> [min, max]

    def walk(self, value, path="$", depth=0):
        if depth > MAX_DEPTH:
            self.types[path]["(nested too deep)"] += 1
            return
        t = type(value).__name__
        self.types[path][t] += 1
        if isinstance(value, dict):
            for k, v in value.items():
                self.walk(v, f"{path}.{k}", depth + 1)
        elif isinstance(value, list):
            lo, hi = self.list_len.get(path, [len(value), len(value)])
            self.list_len[path] = [min(lo, len(value)), max(hi, len(value))]
            for v in value:
                self.walk(v, f"{path}[]", depth + 1)
        elif isinstance(value, str):
            lo, hi = self.str_len.get(path, [len(value), len(value)])
            self.str_len[path] = [min(lo, len(value)), max(hi, len(value))]
        elif isinstance(value, bool):
            pass
        elif isinstance(value, (int, float)):
            if isinstance(value, int) and EPOCH_MS_MIN <= value <= EPOCH_MS_MAX:
                self.num_range_kind[path]["epoch-ms"] += 1
                year = datetime.fromtimestamp(value / 1000, tz=timezone.utc).year
                self.years[path][year] += 1
            elif isinstance(value, int) and -1000 <= value <= 1000:
                self.num_range_kind[path]["small-int"] += 1
                if len(self.num_distinct[path]) <= 50:
                    self.num_distinct[path].add(value)
            else:
                self.num_range_kind[path]["other-number"] += 1

    def report(self, title):
        print(f"\n== JSON shape: {title}")
        for path in sorted(self.types):
            types = ", ".join(f"{t}x{n}" for t, n in self.types[path].most_common())
            extra = []
            if path in self.list_len:
                extra.append(f"list length {self.list_len[path][0]}..{self.list_len[path][1]}")
            if path in self.str_len:
                extra.append(f"string length {self.str_len[path][0]}..{self.str_len[path][1]}")
            kinds = self.num_range_kind.get(path)
            if kinds:
                extra.append("numbers: " + ", ".join(f"{k}x{n}" for k, n in kinds.items()))
                if kinds.get("small-int"):
                    d = self.num_distinct[path]
                    extra.append(f"{len(d)}{'+' if len(d) > 50 else ''} distinct small ints")
            if path in self.years:
                extra.append("per year: " + ", ".join(f"{y}:{n}" for y, n in sorted(self.years[path].items())))
            print(f"  {path}: {types}" + (f"  [{'; '.join(extra)}]" if extra else ""))


def try_json(data: bytes):
    for candidate in (data, _b64(data)):
        if candidate is None:
            continue
        try:
            return json.loads(candidate.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError, RecursionError):
            continue
    return None


def _b64(data: bytes):
    try:
        return base64.b64decode(data.strip(), validate=False)
    except (ValueError, base64.binascii.Error):
        return None


def describe_zip(path):
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        layout = Counter()
        for n in names:
            # Folder names are masked and only known extensions are printed: a member's name can be private text.
            folder = mask_segment(n.split("/")[0]) if "/" in n else "(root)"
            base = n.rsplit("/", 1)[-1]
            ext = base.rsplit(".", 1)[-1].lower() if "." in base else "(none)"
            if ext != "(none)" and ext not in KNOWN_EXTENSIONS:
                ext = "(other)"
            layout[(folder, ext)] += 1
        print(f"== Zip: {len(names)} members")
        for (folder, ext), n in sorted(layout.items()):
            print(f"  {folder}/ *.{ext}: {n}")
        parsed = 0
        for i, n in enumerate(names):
            if n.endswith("/"):
                continue
            data = z.read(n)
            doc = try_json(data)
            if doc is not None:
                parsed += 1
                s = Shape()
                s.walk(doc)
                s.report(f"member #{i + 1} ({len(data)} bytes)")
                if isinstance(doc, dict) and "dayEntries" in doc:
                    import_checks(doc, z)
        if parsed == 0:
            print("  (no member parsed as JSON or base64 JSON)")


HEX32 = re.compile(r"^[0-9a-fA-F]{32}$")


def mask_segment(seg):
    if HEX32.match(seg):
        return "<hex32>"
    if seg.isdigit():
        return f"<digits{len(seg)}>"
    if seg == "":
        return "<empty>"
    return f"<text{len(seg)}>"


KNOWN_EXTENSIONS = {"daylio", "json", "csv", "txt", "jpg", "jpeg", "png", "heic", "heif", "webp",
                    "gif", "mp4", "m4a", "mov", "3gp", "aac", "mp3", "ogg", "wav", "bin"}

LINE_BREAK = re.compile(r"<br\s*/?>|</(p|div|li|h[1-6])\s*>", re.IGNORECASE)
ENTITY = re.compile(r"&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);")
NAMED = {"amp": "&", "lt": "<", "gt": ">", "quot": '"', "apos": "'", "nbsp": " "}


def note_to_plain(html):
    # Mirrors DaylioText.daylioNoteToPlain: what Lattice will read once the note is imported.
    text = LINE_BREAK.sub("\n", html)
    out, i = [], 0
    while True:
        start = text.find("<", i)
        end = text.find(">", start + 1) if start >= 0 else -1
        if start < 0 or end < 0:
            break
        out.append(text[i:start])
        i = end + 1
    out.append(text[i:])

    def entity(m):
        body = m.group(1)
        try:
            if body[:2] in ("#x", "#X"):
                cp = int(body[2:], 16)
            elif body.startswith("#"):
                cp = int(body[1:])
            else:
                return NAMED.get(body.lower(), m.group(0))
            return chr(cp) if 0 <= cp <= 0x10FFFF and not 0xD800 <= cp <= 0xDFFF else m.group(0)
        except ValueError:
            return m.group(0)
    return ENTITY.sub(entity, "".join(out))


def image_kind(head):
    if head[:3] == b"\xff\xd8\xff":
        return "jpeg"
    if head[:8] == b"\x89PNG\r\n\x1a\n":
        return "png"
    if head[4:8] == b"ftyp":
        return "heif/mp4-family"
    if head[:4] == b"RIFF":
        return "riff"
    return "other"


def is_name_char(c):
    # TokenParser: Char.isLetterOrDigit() or '_' (letters, decimal digits); not every \w (e.g. '²').
    # Kotlin tests UTF-16 units, so a character outside the BMP (a surrogate pair) never counts.
    return c == "_" or (ord(c) <= 0xFFFF and (c.isalpha() or c.isdecimal()))


def token_stats(texts, sigil):
    # Same rule as Lattice's TokenParser: the sigil at the start, after whitespace or after one of
    # ([{"' , then letters, digits or _.
    boundary = re.compile(r"(?:^|(?<=[\s(\[{\"']))" + re.escape(sigil))
    notes_with = 0
    total = 0
    distinct = set()
    digit_led = 0
    for t in texts:
        found = []
        for m in boundary.finditer(t):
            end = m.end()
            while end < len(t) and is_name_char(t[end]):
                end += 1
            if end > m.end():
                found.append(t[m.end():end])
        if found:
            notes_with += 1
        total += len(found)
        for name in found:
            distinct.add(name.lower())
            if name[0].isdigit():
                digit_led += 1
    return notes_with, total, len(distinct), digit_led


def category(value):
    # Only integers are printed: a non-standard backup could hold text in a code field.
    return value if isinstance(value, int) and not isinstance(value, bool) else "(not an integer)"


def dicts(value):
    return [v for v in value if isinstance(v, dict)] if isinstance(value, list) else []


def import_checks(doc, z):
    print("\n== Import checks (counts only)")
    try:
        _import_checks(doc, z)
    except (AttributeError, KeyError, TypeError, ValueError, OverflowError, OSError, RecursionError):
        # A malformed field: keep the rest of the report instead of losing it to a traceback.
        print("  (stopped: a field has an unexpected type)")


def _import_checks(doc, z):
    tags = dicts(doc.get("tags"))
    entries = dicts(doc.get("dayEntries"))
    skipped = len(doc.get("dayEntries") or []) - len(entries) if isinstance(doc.get("dayEntries"), list) else 0
    if skipped:
        print(f"  entries that are not objects (skipped): {skipped}")
    used = Counter(t for e in entries for t in (e.get("tags") if isinstance(e.get("tags"), list) else [])
                   if isinstance(t, int))
    by_state = Counter(category(t.get("state")) for t in tags)
    print("  activities per state value: " + ", ".join(f"{k}:{n}" for k, n in sorted(by_state.items(), key=str)))
    used_by_state = Counter(category(t.get("state")) for t in tags if used.get(t.get("id")))
    print("  activities used by at least one entry, per state value: "
          + ", ".join(f"{k}:{n}" for k, n in sorted(used_by_state.items(), key=str)))
    print(f"  activities never used: {sum(1 for t in tags if not used.get(t.get('id')))}")

    names = [n for n in z.namelist() if not n.endswith("/")]
    patterns = Counter("/".join(mask_segment(seg) for seg in n.split("/")) for n in names)
    print("  member path patterns:")
    for pat, n in patterns.most_common():
        print(f"    {pat}: {n}")
    assets = dicts(doc.get("assets"))
    per_type = defaultdict(Counter)
    for a in assets:
        c = str(a.get("checksum", ""))
        # As the importer: the member whose last path segment is the checksum, the last one when several.
        matches = [n for n in names if c and n.rsplit("/", 1)[-1] == c]
        if not matches:
            per_type[category(a.get("type"))]["no member names its checksum"] += 1
            continue
        if len(matches) > 1:
            per_type[category(a.get("type"))]["several members name its checksum"] += 1
        with z.open(matches[-1]) as f:
            per_type[category(a.get("type"))][image_kind(f.read(16))] += 1
    for t, kinds in sorted(per_type.items(), key=lambda kv: str(kv[0])):
        print(f"  asset type {t}: " + ", ".join(f"{k}:{n}" for k, n in kinds.most_common()))

    month_same = month_plus_one = day_same = hour_same = 0
    for e in entries:
        try:
            local = datetime.fromtimestamp((e["datetime"] + e["timeZoneOffset"]) / 1000, tz=timezone.utc)
        except (KeyError, TypeError, ValueError, OSError):
            continue
        month_same += local.month == e.get("month")
        month_plus_one += local.month == (e.get("month", -9) + 1)
        day_same += local.day == e.get("day")
        hour_same += local.hour == e.get("hour")
    print(f"  of {len(entries)} entries, local time from datetime+timeZoneOffset matches:"
          f" month field {month_same}, month field + 1 {month_plus_one}, day {day_same}, hour {hour_same}")

    fields = [[e.get(k) for k in ("note_title", "note") if isinstance(e.get(k), str) and e.get(k).strip()]
              for e in entries]
    fields = [f for f in fields if f]
    raw = [" ".join(f) for f in fields]
    # Tokens are counted in the text Lattice will store: each field converted on its own, then joined.
    texts = ["\n".join(note_to_plain(t) for t in f) for f in fields]
    print(f"  token-like symbols in {len(texts)} notes (with titles), as Lattice would read them:")
    for sigil in "#+~@":
        notes_with, total, distinct, digit_led = token_stats(texts, sigil)
        print(f"    {sigil}: in {notes_with} notes, {total} times, {distinct} distinct words, {digit_led} start with a digit")
    html = sum(1 for t in raw if re.search(r"<[a-zA-Z/][^>]*>", t))
    print(f"  notes containing HTML-like tags: {html}")


def describe_csv(path):
    csv.field_size_limit(64 * 1024 * 1024)  # long notes are fine; the default stops at 128 KB
    try:
        with open(path, newline="", encoding="utf-8-sig") as f:
            rows = list(csv.reader(f))
    except (csv.Error, UnicodeDecodeError):
        print("== CSV: could not be parsed")
        return
    if not rows:
        print("== CSV: empty")
        return
    header, body = rows[0], rows[1:]
    print(f"== CSV: {len(body)} rows, {len(header)} columns")
    years = Counter()
    for c, name in enumerate(header):
        values = [r[c] for r in body if c < len(r)]
        filled = [v for v in values if v.strip()]
        longest = max((len(v) for v in filled), default=0)
        print(f"  column '{name}': {len(filled)} non-empty, max length {longest}")
    for r in body:
        if r and len(r[0]) >= 4 and r[0][:4].isdigit():
            years[r[0][:4]] += 1
    if years:
        print("  rows per year (from column 1): " + ", ".join(f"{y}:{n}" for y, n in sorted(years.items())))


def describe(path):
    if zipfile.is_zipfile(path):
        describe_zip(path)
    elif path.lower().endswith(".csv"):
        describe_csv(path)
    else:
        with open(path, "rb") as f:
            doc = try_json(f.read())
        if doc is None:
            print("Not a zip, CSV, JSON or base64 JSON file.")
            return False
        s = Shape()
        s.walk(doc)
        s.report("file")
    return True


def main():
    if len(sys.argv) not in (2, 3):
        print(__doc__)
        sys.exit(2)
    path = sys.argv[1]
    out = sys.argv[2] if len(sys.argv) == 3 else path + ".shape.txt"
    # Never write the report over the backup itself (a symlink or hard link included).
    if os.path.exists(out) and (os.path.realpath(out) == os.path.realpath(path) or os.path.samefile(out, path)):
        print("The output path is the input file. Choose another output path.")
        sys.exit(2)
    buffer = io.StringIO()
    with contextlib.redirect_stdout(buffer):
        ok = describe(path)
    with open(out, "w", encoding="utf-8") as f:
        f.write(buffer.getvalue())
    print(f"Wrote {out}. Read it before sharing it.")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
