#!/usr/bin/env python3
"""
Writes an INVENTED Daylio backup for testing Lattice's Daylio import.

    python -I tools/make_fake_daylio.py [output.daylio]

Default output: fake-backup.daylio in the current folder. Nothing in it comes
from a real backup: the activities, groups, notes and pictures are made up here.

What it holds (the shape a real backup has):
  - a base64 `backup.daylio` member with dayEntries, customMoods, tags,
    tag_groups and assets (month 0-based, timeZoneOffset in ms);
  - 30 entries over 30 days, half written at UTC-5 and half at UTC+1; entry 8 is
    at 23:40 local at UTC-5 (the next UTC day) and entry 9 at 00:30 local at UTC+1
    (the previous UTC day), so each zone has a local date that differs from UTC;
  - 3 groups of invented activities, one activity archived, one never used,
    and hour ranges for the Sleep tracker;
  - HTML notes (<br>, <b>, entities) and a few titles;
  - 5 small PNG photos (generated with the standard library) under
    `/assets/photos/<year>/<month>/<checksum>` (a leading `/`, as Daylio writes),
    one of them used by two entries;
  - 1 non-photo attachment (an `ftyp M4A ` header) under `/assets/audio/...`.
"""
import base64
import hashlib
import json
import struct
import sys
import zipfile
import zlib
from datetime import datetime, timedelta, timezone

HOUR_MS = 3_600_000


def png(width, height, rgb):
    """A plain RGB PNG with a diagonal stripe, so each picture decodes and differs."""
    rows = bytearray()
    for y in range(height):
        rows.append(0)  # filter: none
        for x in range(width):
            if abs(x - y) < 4:
                rows += bytes((255, 255, 255))
            else:
                rows += bytes(rgb)

    def chunk(kind, data):
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    header = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
            + chunk(b"IDAT", zlib.compress(bytes(rows))) + chunk(b"IEND", b""))


def m4a_like():
    """Only an ISO-BMFF header with an audio brand: enough for the import to call it an 'other' attachment."""
    return struct.pack(">I", 24) + b"ftypM4A " + struct.pack(">I", 0) + b"M4A mp42" + bytes(64)


def checksum(data):
    return hashlib.md5(data).hexdigest()


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "fake-backup.daylio"

    groups = [
        {"id": 1, "name": "Outings", "order": 1},
        {"id": 2, "name": "Rest", "order": 2},
        {"id": 3, "name": "Hobbies", "order": 3},
    ]
    tags = [
        {"id": 10, "name": "park", "id_tag_group": 1, "order": 1, "state": 0},
        {"id": 11, "name": "library", "id_tag_group": 1, "order": 2, "state": 0},
        {"id": 12, "name": "road trip", "id_tag_group": 1, "order": 3, "state": 0},
        {"id": 20, "name": "4-6 hours", "id_tag_group": 2, "order": 1, "state": 0},
        {"id": 21, "name": "6-8 hours", "id_tag_group": 2, "order": 2, "state": 0},
        {"id": 22, "name": "nap", "id_tag_group": 2, "order": 3, "state": 0},
        {"id": 30, "name": "kite flying", "id_tag_group": 3, "order": 1, "state": 0},
        {"id": 31, "name": "origami", "id_tag_group": 3, "order": 2, "state": 1},  # archived
        {"id": 32, "name": "chess puzzles", "id_tag_group": 3, "order": 3, "state": 0},
        {"id": 33, "name": "pottery", "id_tag_group": 3, "order": 4, "state": 0},  # never used
    ]
    moods = [{"id": i, "mood_group_id": i, "custom_name": "", "icon_id": i} for i in range(1, 6)]

    colors = [(200, 80, 60), (60, 140, 200), (90, 170, 90), (220, 180, 40), (140, 90, 180)]
    pictures = [png(96, 64, c) for c in colors]
    audio = m4a_like()

    start = datetime(2023, 3, 1, tzinfo=timezone.utc)
    zones = [-5 * HOUR_MS, 1 * HOUR_MS]
    notes = [
        "Walked the long loop.<br>Sunny &amp; calm.",
        "<b>Good</b> day overall",
        "Read two chapters<br><br>then tea",
        "Folded a <i>crane</i> &lt;finally&gt;",
        "",
    ]
    entries = []
    assets = []
    members = []
    asset_id = 1
    for i in range(30):
        offset = zones[i % 2]
        # Local 08:15 for most; 23:40 at UTC-5 (next UTC day) and 00:30 at UTC+1 (previous UTC day).
        hour, minute = {8: (23, 40), 9: (0, 30)}.get(i, (8, 15))
        local = start + timedelta(days=i, hours=hour, minutes=minute)
        dt = int(local.timestamp() * 1000) - offset
        entry_assets = []
        if i % 6 == 0:
            n = i // 6
            data = pictures[n]
            cs = checksum(data)
            assets.append({"id": asset_id, "checksum": cs, "type": 1})
            members.append((f"/assets/photos/{local.year}/{local.month}/{cs}", data))
            entry_assets.append(asset_id)
            asset_id += 1
        if i == 13:
            entry_assets.append(1)  # the first picture again: one file per use
        if i == 20:
            cs = checksum(audio)
            assets.append({"id": asset_id, "checksum": cs, "type": 2})
            members.append((f"/assets/audio/{local.year}/{local.month}/{cs}", audio))
            entry_assets.append(asset_id)
            asset_id += 1
        entry_tags = [[10], [11], [12, 30], [10, 32], [31]][i % 5] + [[20], [21], [22], []][i % 4]
        entries.append({
            "id": 1000 + i,
            "minute": local.minute,
            "hour": local.hour,
            "day": local.day,
            "month": local.month - 1,  # 0-based, as Daylio writes it
            "year": local.year,
            "datetime": dt,
            "timeZoneOffset": offset,
            "mood": 1 + (i % 5),
            "note": notes[i % 5],
            "note_title": "A title" if i % 10 == 3 else "",
            "tags": entry_tags,
            "assets": entry_assets,
        })

    doc = {
        "version": 15,
        "customMoods": moods,
        "tags": tags,
        "tag_groups": groups,
        "dayEntries": list(reversed(entries)),  # newest first, as Daylio stores them
        "assets": assets,
        "goals": [],
    }
    payload = base64.b64encode(json.dumps(doc).encode("utf-8"))
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("backup.daylio", payload)
        for path, data in members:
            z.writestr(path, data)
    print(f"wrote {out}: {len(entries)} entries, {sum(1 for a in assets if a['type'] == 1)} photo assets "
          f"(6 uses), 1 other attachment")


if __name__ == "__main__":
    main()
