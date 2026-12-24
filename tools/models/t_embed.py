"""LilyGO T-Embed CC1101 Plus, measured from photos and the manufacturer's drawings. Front at z = 0, knob at +x."""
import math, os, random, tempfile
from PIL import Image, ImageDraw, ImageFont
from kit import *

HALF = 29.5          # Centres of the round ends.
WIDTH = 39.0
KNOB = (29.5, 0)
SEAM, FLOOR, BOTTOM = -2.34, -20.1, -27.1
LEDS = [(KNOB[0] + 14 * math.cos(math.radians(a)), 14 * math.sin(math.radians(a))) for a in range(90, -270, -45)]


def pill(d=0.0, seg=22):
    """The outline of the case, d mm further in."""
    return rounded(2 * HALF + WIDTH - 2 * d, WIDTH - 2 * d, WIDTH / 2 - d, seg)


def antenna_picture(right):
    """The printed foils inside the ends: orange copper on black."""
    path = os.path.join(tempfile.gettempdir(), f"foil_{int(right)}.png")
    w, h = 1600, 300
    image = Image.new("RGB", (w, h), (9, 8, 8))
    draw = ImageDraw.Draw(image)
    copper = (206, 84, 26)
    if right:
        draw.rectangle((0, 75, 740, 225), copper)
        draw.rectangle((860, 75, w, 225), copper)
    else:
        def line(points, width=17): draw.line(points, copper, width, joint="curve")
        for y in (22, 64, 128): line([(20, y), (w - 20, y)])
        line([(20, 22), (20, 64)]), line([(w - 20, 64), (w - 20, 128)])
        line([(20, 128), (20, 196), (520, 196), (580, 168), (900, 168), (960, 196), (w - 20, 196)])
        line([(20, 232), (560, 232), (620, 204), (860, 204), (920, 232), (w - 330, 232)])
        line([(20, 232), (20, 282), (300, 282)]), line([(w - 330, 232), (w - 330, 282), (w - 20, 282)])
        for x in (430, 1090): draw.ellipse((x, 240, x + 70, 296), (70, 66, 60))
    image.save(path)
    return path


def label_picture():
    path = os.path.join(tempfile.gettempdir(), "label.png")
    image = Image.new("RGB", (1000, 380), (62, 62, 60))
    draw = ImageDraw.Draw(image)
    random.seed(2)
    for _ in range(260):
        x, y = random.randrange(1000), random.randrange(380)
        draw.line((x, y, x + random.randrange(20, 90), y + random.randrange(-3, 4)), (70, 70, 68))
    font = ImageFont.truetype(FONT, 34)
    draw.text((420, 170), "Taiwan Anjie Electronics", (150, 150, 146), font)
    draw.text((420, 215), "501-00301-00", (150, 150, 146), font)
    image.rotate(180).save(path)
    return path


def arc_foil(name, r, z0, z1, start, end, straight, mat, side=1, seg=48):
    """A strip along the inner wall of one round end, with `straight` mm of the long sides."""
    cx = HALF * side
    points = [(cx - side * straight, -r)] if straight else []
    points += [(cx + side * r * math.cos(a), r * math.sin(a)) for a in (math.radians(start + (end - start) * i / seg) for i in range(seg + 1))]
    if straight: points.append((cx - side * straight, r))
    length = [0]
    for (ax, ay), (bx, by) in zip(points, points[1:]): length.append(length[-1] + math.hypot(bx - ax, by - ay))
    verts = [(x, y, z) for x, y in points for z in (z0, z1)]
    faces = [(2 * i, 2 * i + 2, 2 * i + 3, 2 * i + 1) for i in range(len(points) - 1)]
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(verts, [], faces)
    uv = mesh.uv_layers.new(name="picture")
    for poly in mesh.polygons:
        for li in poly.loop_indices:
            v = mesh.loops[li].vertex_index
            uv.data[li].uv = (length[v // 2] / length[-1], v % 2)
    return link(name, mesh, mat)


def repaint(obj, mat, where):
    """Another material for the faces where(normal, middle) is true."""
    apply(obj)
    obj.data.materials.append(mat)
    for p in obj.data.polygons:
        if where(p.normal, p.center): p.material_index = len(obj.data.materials) - 1


def build():
    """Returns the visible parts by name, everything else is only seen through them."""
    clear = material("clear", (0.95, 0.955, 0.945), 0.12, clear=1, haze=0.17, ior=1.52)
    frost = material("frost", (0.95, 0.955, 0.945), 0.13, clear=1, haze=0.09, ior=1.52)
    crisp = material("crisp", (0.96, 0.97, 0.96), 0.10, clear=1, haze=0.35, ior=1.52)
    edge = material("edge", (0.97, 0.975, 0.965), 0.16, clear=1, haze=0.62, ior=1.52)  # Edges of clear plastic gather light.
    satin = material("satin", (0.95, 0.955, 0.945), 0.42, clear=1, haze=0.30, ior=1.52)
    pcb = material("pcb", (0.012, 0.013, 0.013), 0.45)
    black = material("black", (0.012, 0.012, 0.013), 0.6)
    foam = material("foam", (0.018, 0.018, 0.018), 0.95, spec=0.2)
    silver = material("silver", (0.62, 0.62, 0.60), 0.38, 0.9)
    steel = material("steel", (0.72, 0.71, 0.69), 0.30, 1)
    brass = material("brass", (0.75, 0.52, 0.22), 0.3, 1)
    cream = material("cream", (0.80, 0.72, 0.55), 0.5)
    white = material("white", (0.85, 0.85, 0.82), 0.45)
    blue = material("blue", (0.10, 0.34, 0.55), 0.35)
    gold = material("gold", (0.62, 0.40, 0.18), 0.4, 0.6)
    red = material("red", (0.55, 0.03, 0.02), 0.4)
    yellow = material("yellow", (0.85, 0.62, 0.05), 0.5)
    glass = material("glass", (0.004, 0.004, 0.005), 0.06)
    foil_left = material("foil left", rough=0.4, image=antenna_picture(False))
    foil_right = material("foil right", rough=0.4, image=antenna_picture(True))
    label = material("label", rough=0.6, image=label_picture())
    parts = {}

    # Front
    front = loft("front", [(pill(d), z) for d, z in (
        (1.5, -3.2), (1.5, SEAM), (0.05, SEAM), (0.0, -2.1), (0.1, -1.4), (0.4, -0.8), (0.9, -0.38), (1.5, -0.12), (2.1, 0),
        (2.75, 0), (2.85, -0.45), (3.55, -0.45), (3.65, -0.05))], clear)
    cut(front, [prism("w", rounded(44.6, 24.6, 1.5, 6, (-9.9, 0)), -5, 1),
                cylinder("k", 13.1, -5, 1, KNOB, seg=96),
                turned("k1", [(14.9, -0.55), (14.9, 1), (0, 1)], KNOB),
                cylinder("s1", 0.85, -2.6, 1, (14, 14.0), seg=24), cylinder("s2", 0.85, -2.6, 1, (14, -14.0), seg=24)])
    groove = loft("groove", [(rounded(w, h, r, 6, (-12, 0)), z) for w, h, r, z in (
        (50.8, 27.8, 2.2, 1), (50.8, 27.8, 2.2, -0.35), (50.0, 27.0, 1.8, -0.35), (50.0, 27.0, 1.8, 1))], closed=True)
    cut(front, [groove])
    for k, y in enumerate((13.8, -13.8)):
        cut(front, [cylinder("pad", 1.9, -0.6, 0.12, (18.4, y), bevel=0.05, seg=32)], "UNION")
        cut(front, [turned(f"boss{k}", [(1.7, -1), (1.7, 0.1), (1.45, 0.22), (1.15, 0.22), (1.1, -0.4)], (14, 14.0 if y > 0 else -14.0), seg=32)], "UNION")
        cut(front, [cylinder("s", 0.8, -2.6, 1, (14, 14.0 if y > 0 else -14.0), seg=24)])
    repaint(front, edge, lambda n, at: 0.10 < n.z < 0.94 and at.z > -0.95)
    parts["front"] = front
    lower = []
    for x, w in ((-30, 7), (-19, 4), (-8, 9), (3, 4), (13, 5), (24, 6), (34, 7)):  # Catches under the rim
        for s in (1, -1): lower.append(box("catch", (w, 1.1, 1.7), (x, s * 16.7, -2.9), crisp, 0.12))
    for a in (110, 145, 180, 215, 250):
        lower.append(move(box("catch", (1.1, 5, 1.7), (16.7, 0, -2.9), crisp, 0.12), Matrix.Translation((-HALF, 0, 0)) @ Matrix.Rotation(math.radians(a), 4, "Z")))
    for a in (-70, -35, 0, 35, 70):
        lower.append(move(box("catch", (1.1, 5, 1.7), (16.7, 0, -2.9), crisp, 0.12), Matrix.Translation((HALF, 0, 0)) @ Matrix.Rotation(math.radians(a), 4, "Z")))
    text("lilygo", "LILYGO", 4.1, (-38.7, 0, -1.95), crisp, 0.42, math.pi / 2)

    # Display
    parts["screen"] = prism("screen", rounded(43.8, 23.8, 1.1, 6, (-9.9, 0)), -2.2, -0.42, glass, 0.12)
    box("module", (47, 26.4, 1.6), (-11.4, 0, -3.3), white)
    box("flex", (2.0, 25, 0.12), (-34.6, 0, -2.45), blue)
    box("flex2", (1.4, 25, 0.10), (-36.4, 0, -2.5), gold)
    box("part", (1.6, 2.6, 1.0), (-43.3, 0, -3.4), white, 0.1)
    for y in (-8, -4, 4, 8): box("part", (1.0, 1.6, 0.8), (-41.6, y, -4.5), gold)

    # Board
    prism("board", rounded(94, 34, 17, 20), -6.2, -5.0, pcb)
    box("chip", (7, 7, 0.9), (17, 6, -4.6), black)
    box("chip", (5, 5, 0.9), (17, -5, -4.6), black)
    random.seed(5)
    for _ in range(60):
        a, r = random.uniform(0, 2 * math.pi), random.uniform(6.6, 12.2)
        box("small", (random.uniform(0.6, 1.4), 0.6, 0.5), (KNOB[0] + r * math.cos(a), r * math.sin(a), -4.8), random.choice((white, gold, black, steel)))
    box("encoder", (12, 12, 3.6), (*KNOB, -3.2), steel, 0.3)
    cylinder("shaft", 3.0, -2, 1.4, KNOB, steel)
    box("wroom", (18, 25.5, 3.1), (28, 0, -8.0), steel, 0.2)

    leds = []
    for i, (x, y) in enumerate(LEDS):
        angle = math.atan2(y, x - KNOB[0])
        body = move(box(f"body{i}", (2.2, 2.0, 0.8), (0, 0, 0), white, 0.1), Matrix.Translation((x, y, -4.6)) @ Matrix.Rotation(angle, 4, "Z"))
        lamp = glow(f"led{i}")
        cylinder(f"light{i}", 0.75, -4.22, -4.14, (x, y), lamp, seg=20)
        leds.append(lamp)

    # Wall
    outer = [(0.0, SEAM - 0.1), (0.0, -8.0), (0.35, FLOOR + 0.1)]
    wall = loft("wall", [(pill(d), z) for d, z in outer] + [(pill(1.75), FLOOR + 0.1), (pill(1.4), SEAM - 0.1)], frost, closed=True)

    def wall_box(w, h, x, z, side, r):
        """A hole through the long side `side` (±1) with round corners."""
        tool = prism("hole", rounded(w, h, r, 6), -3, 3)
        return onto_side(move(tool, Matrix.Translation((0, z, 0))), x, side * 18.6, side * math.pi / 2)

    cut(wall, [wall_box(15.6, 6.4, 14, -8.3, -1, 0.3)])
    frame = loft("frame", [(rounded(w, h, r, 4), z) for w, h, r, z in ((17.4, 8.2, .5, -1.5), (17.4, 8.2, .5, .28), (17.0, 7.8, .5, .42), (15.9, 6.7, .3, .42), (15.6, 6.4, .3, .2), (15.6, 6.4, .3, -1.5))], frost, closed=True)
    parts["frame"] = onto_side(move(frame, Matrix.Translation((0, -8.3, 0))), 14, -19.5, -math.pi / 2)
    holes = []
    for row, count in ((-15.2, 4), (-12.7, 5), (-10.2, 4)):
        for i in range(count):
            holes.append(onto_side(cylinder("h", 0.72, -3, 3, ((i - (count - 1) / 2) * 2.9, row), seg=20), 9.5, 18.6, math.pi / 2))
    cut(wall, holes)

    def keyhole(d):
        """Circle and stem of the side key as one outline."""
        r, w, top = 2.55 - d, 2.0 - d, -16.6 + d
        a = math.asin(w / r)
        points = [(r * math.sin(t), -6.6 + r * math.cos(t)) for t in (math.pi - a - (2 * math.pi - 2 * a) * i / 40 for i in range(41))]
        return points + [(-w, top), (w, top)]

    cut(wall, [onto_side(prism("key", keyhole(0), -3, 3), 23.7, 18.6, math.pi / 2)])
    key = prism("key", keyhole(0.3), -1.4, 0.05, frost, 0.1)
    cross = [box("c1", (2.6, 0.7, 0.5), (0, -6.6, 0.15), frost, 0.08), box("c2", (0.7, 2.6, 0.5), (0, -6.6, 0.15), frost, 0.08)]
    cut(key, cross, "UNION")
    parts["key"] = onto_side(key, 23.7, 19.45, math.pi / 2)
    usb = prism("usb", rounded(9.6, 3.9, 1.9, 8), -4, 4)
    cut(wall, [move(onto_side(usb, 47.5, 0, 0), Matrix.Translation((0, 4, -7.2)))])
    parts["wall"] = wall

    # What sits in the openings
    for k, x in enumerate((-3.8, 3.8)):
        shell = prism("jst", rounded(7.2, 3.3, 0.3, 4), -4.5, -0.6, cream, 0.12)
        cut(shell, [prism("in", rounded(6.0, 2.3, 0.2, 4), -3.2, 1)])
        cut(shell, [box("notch", (2.0, 1.0, 2), (0, 1.5, 0)), box("notch", (0.9, 3.0, 1.2), (3.2, -0.4, -0.4))])
        for i in range(4): cut(shell, [cylinder("pin", 0.22, -3.4, -1.2, ((i - 1.5) * 1.25, -0.3), seg=10)], "UNION")
        parts[f"jst{k}"] = onto_side(move(shell, Matrix.Translation((x, -6.9, 0))), 14, -19.5, -math.pi / 2)
    parts["card"] = onto_side(move(prism("card", rounded(11, 0.9, 0.1, 2), -8, -0.35, black, 0.1), Matrix.Translation((0, -10.0, 0))), 14, -19.5, -math.pi / 2)
    parts["slot"] = onto_side(move(box("slot", (14.6, 1.7, 5), (0, 0, -4.4), steel, 0.1), Matrix.Translation((0, -10.0, 0))), 14, -19.5, -math.pi / 2)
    ring = loft("port", [(rounded(w, h, h / 2, 10), z) for w, h, z in ((8.95, 3.2, -7), (8.95, 3.2, 0.0), (8.75, 3.0, 0.08), (8.35, 2.6, 0.0), (8.35, 2.6, -6.5))], steel)
    tongue = box("tongue", (6.6, 0.7, 5), (0, 0, -3.4), black, 0.08)
    for obj in (ring, tongue): move(onto_side(obj, 48.45, 0, 0), Matrix.Translation((0, 4, -7.2)))
    parts["port"], parts["tongue"] = ring, tongue

    # Behind the wall
    arc_foil("antenna", 18.8, -19.4, -5.6, -90, 90, 2.5, foil_left, -1)
    arc_foil("strip", 18.8, -17.9, -11.9, -62, 62, 0, foil_right, 1)
    battery = box("battery", (52, 32, 8.4), (-3.5, 0, -14.6), silver, 1.6, 2)
    box("tape", (5.5, 9, 3), (24, -11, -14.8), yellow, 0.4)
    sheet = move(prism("sheet", [(-17.5, -6.7), (17.5, -6.7), (17.5, 6.7), (-17.5, 6.7)], -0.05, 0, label), Matrix.Translation((0, 0, 0)))
    uv = sheet.data.uv_layers.new(name="picture")
    for poly in sheet.data.polygons:
        for li in poly.loop_indices:
            v = sheet.data.vertices[sheet.data.loops[li].vertex_index].co
            uv.data[li].uv = ((v.x + 17.5) / 35, (v.y + 6.7) / 13.4)
    onto_side(move(sheet, Matrix.Translation((0, -12.7, 0))), -12.5, -18.7, -math.pi / 2)
    wire("wire", [(22, -14.4, -16.8), (26, -14.9, -16.2), (31, -14.6, -12.6), (36, -13.0, -9.6), (39, -9.5, -8.8)], 0.5, red)
    wire("wire", [(22, -14.2, -17.6), (27, -14.6, -17.3), (32.5, -14.1, -13.8), (37, -12.2, -10.6), (39, -8.5, -9.4)], 0.5, black)
    box("speaker", (17, 1.2, 11), (9.5, 16.2, -12.7), black, 0.4)
    for x in (-30.5, 30.5):
        for y in (-12.3, 12.3):
            cylinder("magnet", 4.0, -23.2, -20.6, (x, y), steel, 0.3)
            cylinder("magnet", 4.0, -19.9, -17.8, (x, y), steel, 0.3)
            turned("cup", [(4.9, -20.4), (4.9, -17.2), (4.2, -17.2)], (x, y), crisp, 48)
    for x, y in ((-3, -15.6), (-3, 15.6)): cylinder("insert", 1.6, -20, -17.4, (x, y), brass)
    for x, w in ((-34, 6.5), (-9, 3.6), (31, 8.5)):
        for s in (1, -1): box("clip", (w, 1.0, 2.6), (x, s * 17.4, -4.2), crisp, 0.15)

    # Magnetic base
    base = loft("base", [(pill(d), z) for d, z in (
        (0.45, FLOOR), (0.14, FLOOR - 0.5), (0.24, -26.1), (0.6, -26.8), (1.2, BOTTOM), (2.0, BOTTOM), (2.1, -26.3))], frost)
    base.data.flip_normals()
    cut(base, [prism("hollow", pill(1.7), FLOOR + 1, -24.6)])
    parts["base"] = base
    for x, w in ((-14, 3), (0, 9), (14, 3)):
        for s in (1, -1): box("clip", (w, 1.2, 2.6), (x, s * 17.0, -22.2), crisp, 0.15)
    pad = prism("pad", pill(2.2), -27.0, -26.2, foam)
    cuts = []
    for x in (-15.5, 15.5):
        cuts += [box("gap", (1.7, 4.4, 3), (x, y, -26.6)) for y in (-14.6, -5.6, 5.6, 14.6)]
    cut(pad, cuts + [cylinder("eye", 2.9, -29, -25, (-21.5, 0)), cylinder("eye", 2.9, -29, -25, (20.5, 0))])
    parts["pad"] = pad

    # Knob
    knob = turned("knob", [(9.8, -1.5), (11.9, -1.5), (11.95, 3.3), (11.8, 3.65), (11.45, 3.8), (10.95, 3.8), (10.75, 3.6), (10.7, 3.25),
                           (5.6, 3.25), (5.5, 3.6), (5.2, 3.95), (4.7, 4.05), (4.1, 4.05), (3.8, 3.8), (3.5, 3.0), (2.4, 2.9), (2.3, 1.6)], KNOB, clear)
    cut(knob, [turned("inside", [(9.9, -3), (9.9, 1.6), (3.4, 1.6), (3.4, -3)], KNOB)])
    for i in range(6):
        middle = math.radians(60 * i + 30)
        def at(r, a): return KNOB[0] + r * math.cos(middle + a), KNOB[1] + r * math.sin(middle + a)
        wide = [at(10.35, (t / 8 - 0.5) * math.radians(54)) for t in range(9)]
        near = [at(7.6, math.radians(24)), at(6.1, math.radians(13)), at(6.1, math.radians(-13)), at(7.6, math.radians(-24))]
        pad_ = prism("field", wide + near, 3.0, 3.86, clear, 0.2)
        cut(knob, [pad_], "UNION")
        for a in (-13, 13):
            cut(knob, [cylinder("dimple", 0.5, 3.4, 5, at(9.0, math.radians(a)), seg=16)])
    repaint(knob, satin, lambda n, at: n.z < -0.5 and at.z > 1)  # Matte below, so the encoder is only a shadow.
    repaint(knob, edge, lambda n, at: n.z < 0.94 and n.z > -0.3 and at.z > 2.95)
    parts["knob"] = knob
    screw = turned("screw", [(2.2, 1.7), (2.2, 2.7), (1.9, 3.05), (1.2, 3.2), (0, 3.22)], KNOB, steel, 40)
    for a in (0, math.pi / 2):
        cut(screw, [move(box("slot", (2.9, 0.62, 2), (0, 0, 3.6)), Matrix.Translation((*KNOB, 0)) @ Matrix.Rotation(a + 0.5, 4, "Z"))])
    parts["screw"] = screw

    for obj in list(bpy.context.scene.objects):
        if obj.type == "MESH":
            apply(obj)
            if obj.name not in ("antenna", "strip"): smooth(obj)
    return parts, leds


MOVING = {"knob": "knob", "screw": "knob", "key": "key", "screen": "screen"}

# How bake.py lays out the texture, in pixels of 2048: x, y, pixels per mm, then the corner of the part that goes there.
ROWS = 2
CENTRE = {"knob": KNOB}
LOOSE = {"jst0", "jst1", "card", "slot", "port", "tongue", "frame"}
ATLAS = {
    ("body", "top"): (4, 4, 15.8, -49.1, -19.6),
    ("body", "bottom"): (4, 1352, 7.8, 49.1, -19.6),
    ("body", "side"): (12, 632, 12.8, 0, -27.2, 0.9, 356),  # The last two: how far from the outline, height of a row
    ("knob", "top"): (1566, 4, 20.0, 17.4, -12.1),
    ("knob", "side"): (790, 1356, 12.8, 0, -1.6, 11.9),
    "rest": (4, 1670, 2040, 374),
}


def outline(): return pill(0)
