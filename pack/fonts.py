#!/usr/bin/env python3
"""Makes app/src/main/text/fonts out of the Liberation fonts: Windows' usual fonts are looked for by their exact
names, which these get, as Proton does it. They have the same widths, and are not the fonts of those names.

fonts.py FOLDER   with the .ttf files of github.com/liberationfonts/liberation-fonts, release 2.1.5
"""
import sys
from pathlib import Path
from fontTools.ttLib import TTFont

FAMILIES = {"Sans": ("Arial", "Arial", "MT", "arial"), "Serif": ("Times New Roman", "TimesNewRomanPS", "MT", "times"), "Mono": ("Courier New", "CourierNewPS", "MT", "cour")}
STYLES = {"Regular": "", "Bold": "bd", "Italic": "i", "BoldItalic": "bi"}
out = Path(__file__).parent.parent / "app/src/main/text/fonts"
out.mkdir(parents=True, exist_ok=True)
for kind, (family, post, tail, file) in FAMILIES.items():
    for style, short in STYLES.items():
        f = TTFont(Path(sys.argv[1]) / f"Liberation{kind}-{style}.ttf", recalcTimestamp=False)
        words = style.replace("BoldItalic", "Bold Italic")
        full = family if style == "Regular" else f"{family} {words}"
        name = {1: family, 2: words, 3: f"DirectGames:{full}:2.1.5", 4: full, 6: post + ("" if style == "Regular" else "-" + style) + tail}
        t = f["name"]
        # The old name is the makers' own: a changed font may not carry it. Copyright and licence stay.
        t.names = [n for n in t.names if n.nameID not in (7, 16, 17, 18, 21, 22, 25)]
        for n in t.names:
            if n.nameID in name: n.string = name[n.nameID]
        f.save(out / f"{file}{short}.ttf")
        print(file + short, full, name[6])
