# SPDX-License-Identifier: GPL-3.0-only
"""Generate a scrollable library of independent HUD theme examples."""
from zipfile import ZipFile, ZIP_DEFLATED
from sys import argv

colors = [
    ("Снег", "ffffff"), ("Лимон", "ffeb62"), ("Мандарин", "ff9849"),
    ("Коралл", "ff7469"), ("Роза", "ff93c4"), ("Сирень", "deaeff"),
    ("Лаванда", "b3afff"), ("Небо", "83c5ff"), ("Лёд", "8ff5ff"),
    ("Мята", "72edbd"), ("Лайм", "b8ff6a"), ("Песок", "ffdb9a"),
]

with ZipFile(argv[1], "w", ZIP_DEFLATED) as out:
    for index, (name, color) in enumerate(colors, 1):
        path = f"palette/{index:02}/"
        values = ", ".join(f"{n / 255:.6f}" for n in bytes.fromhex(color))
        out.writestr(path + "info.txt", f"name=HUD {index:02} · {name}\nauthor=openTD\ndescription=Цвет #{color}. Включайте только одну схему.")
        out.writestr(path + "main.lua", f"function init() UiSetAccent({values}) end\n")
