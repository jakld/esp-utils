"""M5Stack AtomS3 Lite, measured from photos: 24 x 24 x 9.5 mm. Top at z = 0, USB-C at -y."""
import math, os, tempfile
from PIL import Image, ImageDraw, ImageFont
from kit import *

SIZE, CORNER, HEIGHT, SEAM = 24.0, 3.3, 9.5, -4.7
INTER = os.path.join(ROOT, "app/src/main/res/font/inter_semibold.ttf")


def square(d=0.0): return rounded(SIZE - 2 * d, SIZE - 2 * d, max(CORNER - d, 0.4), 12)


def picture_file(name, image):
    path = os.path.join(tempfile.gettempdir(), name + ".png")
    image.save(path)
    return path


def side_label():
    image = Image.new("RGB", (1080, 400), (226, 221, 208))
    draw = ImageDraw.Draw(image)
    draw.rectangle((0, 0, 1080, 175), (74, 73, 70))
    draw.text((36, 86), "ATOMS3-LITE", (18, 18, 18), ImageFont.truetype(FONT, 150), anchor="lm")
    font = ImageFont.truetype(INTER, 78)
    draw.ellipse((30, 200, 108, 278), outline=(30, 30, 30), width=8)
    draw.text((69, 239), "R", (30, 30, 30), ImageFont.truetype(INTER, 50), anchor="mm")
    draw.text((130, 240), "211-221010  CE  FC", (30, 30, 30), font, anchor="lm")
    draw.text((30, 338), "FCC ID: 2AN3WM5ATOMS3", (30, 30, 30), font, anchor="lm")
    return picture_file("atom_side", image)


def bottom_label():
    w, h = 1000, 1200
    image = Image.new("RGB", (w, h), (214, 210, 200))
    draw = ImageDraw.Draw(image)
    big, mid, small = (ImageFont.truetype(FONT, n) for n in (190, 84, 60))
    draw.text((40, 110), "ATOM", (30, 30, 32), big, anchor="lm")
    draw.rounded_rectangle((720, 30, 950, 190), 30, outline=(200, 60, 40), width=10)
    draw.text((835, 110), "S3", (200, 60, 40), mid, anchor="mm")
    draw.rectangle((40, 220, 640, 320), (52, 110, 190))
    draw.text((340, 270), "LITE", (240, 240, 240), mid, anchor="mm")
    for i, (body, tone) in enumerate((("G5", (60, 150, 90)), ("G6", (60, 150, 90)), ("G7", (60, 150, 90)), ("G8", (60, 150, 90)))):
        draw.rounded_rectangle((830, 420 + i * 150, 970, 540 + i * 150), 20, tone)
        draw.text((900, 480 + i * 150), body, (240, 240, 240), small, anchor="mm")
    for i, (body, tone) in enumerate((("G38", (60, 150, 90)), ("G39", (60, 150, 90)), ("5V", (200, 60, 40)), ("G", (40, 40, 42)), ("3V3", (225, 120, 40)))):
        draw.rounded_rectangle((30, 390 + i * 130, 190, 500 + i * 130), 20, tone)
        draw.text((110, 445 + i * 130), body, (240, 240, 240), small, anchor="mm")
    for i, line in enumerate(("ESP32-S3FN8", "IR: G4", "BTN: G41", "RGB: G35")):
        draw.text((510, 440 + i * 100), line, (40, 40, 42), small, anchor="mm")
    draw.ellipse((450, 860, 570, 980), (232, 170, 40), (40, 40, 42), 10)
    draw.text((510, 1100), "PORT.A", (40, 40, 42), small, anchor="mm")
    return picture_file("atom_bottom", image)


def flat(name, w, h, mat, thick=0.05):
    """A sticker lying around the origin, picture upright."""
    obj = prism(name, [(-w / 2, -h / 2), (w / 2, -h / 2), (w / 2, h / 2), (-w / 2, h / 2)], 0, thick, mat)
    uv = obj.data.uv_layers.new(name="picture")
    for poly in obj.data.polygons:
        for li in poly.loop_indices:
            v = obj.data.vertices[obj.data.loops[li].vertex_index].co
            uv.data[li].uv = (v.x / w + 0.5, v.y / h + 0.5)
    return obj


def build():
    plastic = material("plastic", (0.80, 0.775, 0.71), 0.42, haze=0.16, spec=0.45)
    cream = material("cream", (0.74, 0.66, 0.49), 0.45)
    black = material("black", (0.014, 0.014, 0.015), 0.5)
    pcb = material("pcb", (0.02, 0.022, 0.024), 0.5)
    steel = material("steel", (0.70, 0.69, 0.66), 0.27, 1)
    dark = material("dark", (0.10, 0.10, 0.10), 0.5, 1)
    gold = material("gold", (0.75, 0.55, 0.25), 0.3, 1)
    side = material("side label", rough=0.55, image=side_label(), spec=0.3)
    below = material("bottom label", rough=0.35, image=bottom_label())
    parts = {}

    def ring(d, z0, z1): return [(square(d), z0), (square(d), z1)]

    # Two half shells with a fine seam
    top = loft("top", [(square(d), z) for d, z in ((0.12, SEAM), (0.0, SEAM + 0.12), (0.0, -0.75), (0.07, -0.42), (0.25, -0.16), (0.5, -0.03), (0.75, 0))], plastic)
    cut(top, [loft("in", ring(1.1, SEAM - 1, -1.15))])
    lower = loft("lower", [(square(d), z) for d, z in ((0.75, -HEIGHT), (0.5, -HEIGHT + 0.03), (0.25, -HEIGHT + 0.16), (0.07, -HEIGHT + 0.42), (0.0, -HEIGHT + 0.75), (0.0, SEAM - 0.12), (0.12, SEAM))], plastic)
    cut(lower, [loft("in", ring(1.1, -HEIGHT + 1.1, SEAM + 1))])

    # Button: free on three sides, on the fourth it bends
    def key(d): return rounded(13.6 - 2 * d, 13.6 - 2 * d, 1.9 - d, 8, (0, 0.55))
    cut(top, [prism("k", [(x, max(y, -4.95)) for x, y in key(0)], -3, 1)])
    button = prism("button", [(x, max(y, -4.95)) for x, y in key(0.42)], -1.15, 0, plastic, 0.1)
    cut(button, [prism("led", rounded(2.7, 0.62, 0.3, 6, (0, -0.75)), -3, 1)])
    parts["button"] = button
    parts["lens"] = prism("lens", rounded(2.68, 0.60, 0.3, 6, (0, -0.75)), -0.9, -0.12, material("lens", (0.92, 0.90, 0.86), 0.35, clear=1, haze=0.55))
    box("dome", (5, 5, 0.8), (0, 3, -2.4), dark, 0.2)

    # USB-C, open at the top
    cut(top, [box("u", (9.0, 9, 6), (0, -9.2, -1.5))])
    cut(lower, [box("u", (9.0, 3, 1.4), (0, -11.5, SEAM - 0.2))])
    shell = prism("usb", rounded(8.86, 3.16, 1.5, 10), 0, 7.3, steel)
    cut(shell, [prism("h", rounded(8.26, 2.56, 1.25, 10), 0.3, 8)])
    move(shell, Matrix.Translation((0, -4.75, -1.72)) @ Matrix.Rotation(math.pi / 2, 4, "X"))
    for x in (-1.9, 1.9):  # Spring tongues
        cut(shell, [loft("t", [(rounded(w, h, 0.5, 4, (x, -8.6)), z) for w, h, z in ((1.5, 3.2, -0.5), (1.5, 3.2, 0.2), (1.1, 2.8, 0.2), (1.1, 2.8, -0.5))], closed=True)])
    for x in (-3.1, -0.0, 3.1): cut(shell, [box("s", (0.55, 0.5, 1), (x, -5.6, -0.1))])
    parts["usb"] = shell
    parts["tongue"] = box("tongue", (6.5, 5.4, 0.7), (0, -8.6, -1.72), black, 0.08)

    # Reset, a tab around the edge
    cut(top, [box("r", (3.2, 6.4, 8), (-11.6, 4.7, -1.0))])
    cut(lower, [box("r", (2.2, 6.4, 1.6), (-11.9, 4.7, SEAM))])
    reset_ = loft("reset", [(rounded(2.0 - 2 * d, 4.7 - 2 * d, 0.4, 4, (-10.95 + 0.0, 4.7)), z) for d, z in ((0.1, -5.2), (0, -5.0), (0, -0.55), (0.12, -0.3), (0.3, -0.22))], plastic)
    parts["reset"] = reset_
    box("behind", (1, 6.4, 6), (-9.6, 4.7, -3), pcb)

    # Sides
    cut(lower, [box("l", (17.6, 0.6, 3.2), (0, 12.1, -7.0), r=0)])
    cut(top, [box("l", (17.6, 0.6, 2.9), (0, 12.1, -3.6)), box("n", (0.8, 1.2, 0.8), (-9.6, 12.1, -4.2))])
    parts["label"] = onto_side(move(flat("label", 17.2, 6.3, side), Matrix.Translation((0, -5.4, 0))), 0, 11.79, math.pi / 2)
    mark = move(text("mark", "M5", 3.4, (0, 0, 0), plastic, 0.10), Matrix.Translation((6.0, -2.6, 0)))
    parts["mark"] = onto_side(mark, 11.98, 0, 0)

    # Grove port and board
    cut(lower, [box("g", (11.6, 6, 4.2), (0, -10.5, -7.4)), box("g2", (9.2, 6.2, 5), (0, -9.6, -9))])
    grove = box("grove", (11.0, 6.6, 4.6), (0, -8.6, -7.25), cream, 0.15)
    cut(grove, [box("i", (8.6, 6, 3.4), (0, -10.6, -7.15)), box("i2", (4.4, 5, 2), (0, -11.4, -9.2)), box("i3", (12, 1.2, 1.6), (0, -10.6, -7.2))])
    for i in range(4): cut(grove, [box("p", (0.5, 4.2, 0.5), ((i - 1.5) * 2, -8.4, -7.1), gold)], "UNION")
    parts["grove"] = grove
    parts["board"] = box("board", (10.6, 14, 1.0), (0, -4.9, -4.4), pcb)
    box("inside", (21, 21, 0.8), (0, 0.3, -4.3), pcb)
    for x, n, y0 in ((-9.3, 5, -4.6), (9.3, 4, -4.6)):
        length = n * 2.54
        cut(lower, [box("h", (2.7, length + 0.2, 4), (x, y0 + length / 2, -9.2))])
        header = box(f"header{n}", (2.5, length, 4), (x, y0 + length / 2, -7.35), black, 0.08)
        cut(header, [box("p", (0.9, 0.9, 3), (x, y0 + (i + 0.5) * 2.54, -9.3)) for i in range(n)])
        parts[f"header{n}"] = header
    sticker = move(flat("sticker", 12.6, 15.2, below), Matrix.Rotation(math.pi, 4, "Y"))
    parts["sticker"] = move(sticker, Matrix.Translation((0, 3.0, -HEIGHT - 0.01)))

    lamp = glow("led0")
    box("ledbody", (2.0, 2.0, 0.7), (0, -0.75, -2.2), cream)
    cylinder("light", 0.8, -1.84, -1.78, (0, -0.75), lamp, seg=20)
    parts["top"], parts["lower"] = top, lower

    for obj in list(bpy.context.scene.objects):
        if obj.type == "MESH":
            apply(obj)
            smooth(obj)
    return parts, [lamp]


MOVING = {"button": "button", "lens": "button"}
ROWS = 1
CENTRE = {}
LOOSE = {"usb", "tongue", "grove", "board", "header4", "header5", "mark", "reset", "lens"}
ATLAS = {
    ("body", "top"): (4, 4, 41.5, -12.05, -12.05),
    ("button", "top"): (1010, 4, 41.5, -6.6, -5.1),
    ("body", "bottom"): (1010, 540, 21, 12.05, -12.05),
    ("body", "side"): (10, 1060, 22.4, 0, -9.6, 0.8, 0),
    "label": (1564, 60, 27.6, 8.6, -8.55),
    "sticker": (1564, 540, 36, 6.3, -4.6),
    "rest": (4, 1300, 2040, 744),
}


def outline(): return square(0)
