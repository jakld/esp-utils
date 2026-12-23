#!/usr/bin/env python3
"""Turns the app's fonts into the smooth font format (VLW) of the T-Embed's display library. Needs python3-pil."""
import os, struct
from PIL import Image, ImageDraw, ImageFont

root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
source = os.path.join(root, "app/src/main/res/font")
CHARS = sorted(set(map(chr, range(0x21, 0x7F))) | set("ÄÖÜäöüß°·–…→←„“”’×µ"))

for name, file, size in (("small", "inter_medium", 15), ("title", "space_grotesk_bold", 23), ("huge", "space_grotesk_bold", 40)):
    font = ImageFont.truetype(os.path.join(source, file + ".ttf"), size)
    ascent, descent = font.getmetrics()
    table, bitmaps = b"", b""
    chars = [c for c in CHARS if font.getmask(c).getbbox()]
    for c in chars:
        x0, y0, x1, y1 = font.getbbox(c, anchor="ls")
        image = Image.new("L", (x1 - x0, y1 - y0))
        ImageDraw.Draw(image).text((-x0, -y0), c, 255, font, anchor="ls")
        table += struct.pack(">7i", ord(c), y1 - y0, x1 - x0, round(font.getlength(c)), -y0, x0, 0)
        bitmaps += image.tobytes()
    data = struct.pack(">6i", len(chars), 11, size, 0, ascent, descent) + table + bitmaps
    open(os.path.join(root, f"firmware/src/fonts/{name}.vlw"), "wb").write(data)
    print(name, len(chars), "glyphs", len(data), "bytes")
