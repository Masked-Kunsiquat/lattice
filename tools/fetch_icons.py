"""Fetch Material Symbols Rounded icons as Compose-ready XML vector drawables.

Usage: python -I tools/fetch_icons.py <out_dir> <name>[:fill] ...

Each icon comes from Google's material-design-icons repository (Apache License 2.0):
symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml (or <name>_fill1_24px.xml with
":fill"), saved as <name>.xml (or <name>_filled.xml). Compose Multiplatform needs two changes:
every android:fillColor becomes "#000000" (a colour reference such as @android:color/white crashes
with "Invalid color value"), and the android:tint attribute is removed (Compose ignores it; the
colour comes from Icon's tint). Everything else, android:autoMirrored included, is kept.
"""

import re
import sys
import urllib.error
import urllib.request

BASE = "https://raw.githubusercontent.com/google/material-design-icons/master/symbols/android"


def normalise(xml: str) -> str:
    xml = re.sub(r'android:fillColor="[^"]*"', 'android:fillColor="#000000"', xml)
    xml = re.sub(r'\s*android:tint="[^"]*"', "", xml)
    return xml


def fetch(name: str, filled: bool) -> str:
    file = f"{name}_fill1_24px.xml" if filled else f"{name}_24px.xml"
    url = f"{BASE}/{name}/materialsymbolsrounded/{file}"
    with urllib.request.urlopen(url, timeout=30) as response:
        return response.read().decode("utf-8")


def main(argv: list[str]) -> int:
    if len(argv) < 3:
        print(__doc__)
        return 2
    out_dir = argv[1]
    specs = [spec.partition(":") for spec in argv[2:]]
    # Check every name first: a name goes into a URL and a file path.
    for name, _, flag in specs:
        if not re.fullmatch(r"[a-z0-9_]+", name) or flag not in ("", "fill"):
            print(f"not an icon name: {name + (':' + flag if flag else '')!r} (lowercase letters, digits and _, then optionally :fill)")
            return 2
    for name, _, flag in specs:
        spec = name + (":" + flag if flag else "")
        filled = flag == "fill"
        try:
            xml = normalise(fetch(name, filled))
        except (urllib.error.URLError, TimeoutError) as e:
            print(f"{spec}: could not fetch ({e}); icons before it were written")
            return 1
        if re.search(r'="[@?]', xml):
            print(f"{spec}: still holds a reference after normalising")
            return 1
        target = f"{out_dir}/{name}{'_filled' if filled else ''}.xml"
        with open(target, "w", encoding="utf-8", newline="\n") as f:
            f.write(xml)
        print(target)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
