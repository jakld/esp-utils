"""Builds a device, bakes how it looks and how each LED lights it up, and writes the app's assets.

    blender -b --factory-startup -P tools/models/bake.py -- t_embed [quality] [folder] [look]

Everything one sees through the clear case ends up in the texture of its surface, traced with real refraction. The app
only adds reflections and the colour of the LEDs. Quality 1 takes about half an hour, 0.05 is enough to check shapes.

Output in app/src/main/assets/models: <name>.mesh, <name>_look.webp, <name>_led<k>.webp"""
import json, math, os, random, struct, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, "/usr/lib/python3/dist-packages"]
import numpy as np
from PIL import Image
from kit import *

args = sys.argv[sys.argv.index("--") + 1:]
NAME = args[0]
QUALITY = float(args[1]) if len(args) > 1 else 1.0
OUT = args[2] if len(args) > 2 and args[2] != "look" else os.path.join(ROOT, "app/src/main/assets/models")
LOOK, LIGHT = (2048, 1024) if QUALITY > 0.2 else (1024, 512)
os.makedirs(OUT, exist_ok=True)
clock = time.time()


def log(*a): print(f"## {time.time() - clock:6.1f}", *a, flush=True)


# Surfaces nobody can see get no space in the textures and stay out of the app.

def visible_faces(parts):
    verts, polys = [], []
    for obj in [o for o in bpy.context.scene.objects if o.type == "MESH"]:
        base = len(verts)
        verts += [v.co for v in obj.data.vertices]
        polys += [[base + i for i in p.vertices] for p in obj.data.polygons]
    tree = BVHTree.FromPolygons(verts, polys)
    random.seed(1)
    rays = []
    while len(rays) < 90:
        v = Vector([random.gauss(0, 1) for _ in range(3)]).normalized()
        if v.z > 0.06: rays.append(v)
    seen = {}
    for name, obj in parts.items():
        mesh, keep = obj.data, []
        for p in mesh.polygons:
            turn = p.normal.to_track_quat("Z", "Y")
            points = [p.center] + [p.center.lerp(mesh.vertices[i].co, 0.85) for i in p.vertices[:8]]
            # A few rays find their way out of any gap, so that is not enough to count.
            if any(sum(tree.ray_cast(at + p.normal * 0.004, turn @ r)[0] is None for r in rays) >= 5 for at in points): keep.append(p.index)
        seen[name] = set(keep)
    return seen


def unwrap(parts, seen, device):
    """The large surfaces are laid out as whole pictures: seen from above, from below, and the wall unrolled.
    What is left goes into one strip of small pieces. device.ATLAS has the places in pixels of a 2048 texture."""
    outline = device.outline()
    along = [0]
    for (ax, ay), (bx, by) in zip(outline, outline[1:] + outline[:1]): along.append(along[-1] + math.hypot(bx - ax, by - ay))

    def unroll(x, y):
        """Distance along the outline and from it."""
        best = (1e9, 0)
        for i, (ax, ay) in enumerate(outline):
            bx, by = outline[(i + 1) % len(outline)]
            length = along[i + 1] - along[i]
            if length < 1e-6: continue
            t = max(0, min(1, ((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / length ** 2))
            best = min(best, (math.hypot(ax + t * (bx - ax) - x, ay + t * (by - ay) - y), along[i] + t * length))
        return best[1], best[0]

    rest = {}
    for name, obj in parts.items():
        mesh, group = obj.data, device.MOVING.get(name, "body")
        layer = mesh.uv_layers.new(name="atlas")  # "picture" stays, stickers need it.
        layer.active = layer.active_render = True
        uv = layer.data
        rest[name] = []
        for p in mesh.polygons:
            corners = [(li, mesh.vertices[mesh.loops[li].vertex_index].co) for li in p.loop_indices]
            if p.index not in seen[name]:
                for li, _ in corners: uv[li].uv = (-5, -5)
                continue
            facing = "top" if p.normal.z > 0.45 else "bottom" if p.normal.z < -0.45 else "side"
            if name in device.ATLAS and facing == "side": facing = "back"
            place = device.ATLAS.get(name if facing in ("back", "bottom") and name in device.ATLAS else (group, facing))
            if place is None or name in device.LOOSE:
                rest[name].append(p.index)
                continue
            px, py, scale, x0, y0 = place[:5]
            if facing == "back":
                points = [(x0 - c.x, c.z - y0) for _, c in corners]
            elif facing != "side":
                sign = 1 if facing == "top" else -1
                points = [((c.x - x0) * sign, c.y - y0) for _, c in corners]
            else:
                cx, cy = device.CENTRE.get(group, (0, 0))
                if group != "body":  # A round part
                    radius = place[5]
                    middle = math.atan2(p.center.y - cy, p.center.x - cx)
                    if math.hypot(p.center.x - cx, p.center.y - cy) < radius - 0.6:
                        rest[name].append(p.index)
                        continue
                    points = []
                    for _, c in corners:
                        a = math.atan2(c.y - cy, c.x - cx)
                        a += 2 * math.pi * round((middle - a) / (2 * math.pi))
                        points.append(((a + math.pi) * radius, c.z - y0))
                else:
                    middle, away = unroll(p.center.x, p.center.y)
                    if away > place[5]:
                        rest[name].append(p.index)
                        continue
                    points = []
                    for _, c in corners:
                        at = unroll(c.x, c.y)[0]
                        points.append((at + along[-1] * round((middle - at) / along[-1]), c.z - y0))
                    row = int(middle // (along[-1] / device.ROWS))
                    points = [(at - row * along[-1] / device.ROWS, z) for at, z in points]
                    py = py + row * place[6]
            for (li, _), (u, v) in zip(corners, points): uv[li].uv = ((px + u * scale) / 2048, (py + v * scale) / 2048)

    # The strip for the rest: packed in a square that is then stretched, so the pieces are squeezed before.
    px, py, w, h = device.ATLAS["rest"]
    bpy.ops.object.select_all(action="DESELECT")
    bpy.context.scene.tool_settings.mesh_select_mode = (False, False, True)
    for name, obj in parts.items():
        obj.select_set(True)
        bpy.context.view_layer.objects.active = obj
        for v in obj.data.vertices: v.select = False
        for e in obj.data.edges: e.select = False
        chosen = set(rest[name])
        for p in obj.data.polygons: p.select = p.index in chosen
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.uv.smart_project(angle_limit=math.radians(60), island_margin=0.0, correct_aspect=False, scale_to_bounds=False)
    bpy.ops.uv.select_all(action="SELECT")
    bpy.ops.uv.average_islands_scale()
    bpy.ops.object.mode_set(mode="OBJECT")
    each = [(obj.data.uv_layers["atlas"].data[li], li) for name, obj in parts.items() for i in rest[name] for li in obj.data.polygons[i].loop_indices]
    for loop, _ in each: loop.uv = (loop.uv[1] * h / w, loop.uv[0])  # Long pieces lie down.
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.uv.select_all(action="SELECT")
    bpy.ops.uv.pack_islands(margin=0.004, rotate=False, shape_method="CONCAVE" if QUALITY > 0.2 else "AABB")
    bpy.ops.object.mode_set(mode="OBJECT")
    for name, obj in parts.items():
        uv = obj.data.uv_layers["atlas"].data
        for i in rest[name]:
            for li in obj.data.polygons[i].loop_indices:
                u, v = uv[li].uv
                uv[li].uv = ((px + u * w) / 2048, (py + v * h) / 2048)
    log("rest", {k: len(v) for k, v in rest.items()})


# Baking

def bake(parts, size, samples, seed=0):
    image = bpy.data.images.new("bake", size, size, alpha=True, float_buffer=True)
    image.colorspace_settings.name = "Non-Color"
    image.generated_color = (0, 0, 0, 0)
    for m in {s.material for o in parts.values() for s in o.material_slots}:
        node = m.node_tree.nodes.get("target") or m.node_tree.nodes.new("ShaderNodeTexImage")
        node.name, node.image = "target", image
        m.node_tree.nodes.active = node
    s = bpy.context.scene
    s.cycles.samples, s.cycles.seed = max(4, int(samples * QUALITY)), seed
    b = s.render.bake
    b.use_pass_direct = b.use_pass_indirect = b.use_pass_diffuse = b.use_pass_transmission = b.use_pass_emit = True
    b.use_pass_glossy = False
    b.margin, b.margin_type = 3, "ADJACENT_FACES"
    bpy.ops.object.bake(type="COMBINED", use_clear=False)
    out = np.empty(size * size * 4, np.float32)
    image.pixels.foreach_get(out)
    bpy.data.images.remove(image)
    return np.nan_to_num(out.reshape(size, size, 4)[..., :3])


def smooth_noise(a, b, strength=1.0):
    """Edge-keeping filter. Two bakes with different noise tell how much of a difference is noise."""
    def roll(x, dy, dx): return np.roll(x, (dy, dx), (0, 1))
    def blur(x, r=2):
        for axis in (0, 1): x = sum(np.roll(x, k, axis) for k in range(-r, r + 1)) / (2 * r + 1)
        return x
    x = np.sqrt(np.maximum((a + b) / 2, 0))  # Noise is more even in this scale.
    noise = blur(np.abs(np.sqrt(np.maximum(a, 0)) - np.sqrt(np.maximum(b, 0))).mean(-1), 3) * 0.6 + 1e-4
    around = np.stack([roll(x, dy, dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1) if dy or dx])
    x = np.clip(x, np.sort(around, 0)[1], np.sort(around, 0)[-2])  # Single bright dots
    for step in (1, 2, 4):
        total, weight = x.copy(), np.ones(x.shape[:2], np.float32)
        for dy in (-2, -1, 0, 1, 2):
            for dx in (-2, -1, 0, 1, 2):
                if not (dy or dx): continue
                other = roll(x, dy * step, dx * step)
                d = np.abs(other - x).mean(-1) / (noise * 2.2 * strength / math.sqrt(step))
                w = np.exp(-d * d - (dx * dx + dy * dy) / 5)
                total += other * w[..., None]
                weight += w
        x = total / weight[..., None]
    return x * x


# Mesh

def tangent_frame(n):
    """Quaternion (x, y, z, w) that turns +z to the normal. The app has no normal maps, so any tangent will do."""
    q = Vector((0, 0, 1)).rotation_difference(n)
    q.normalize()
    if q.w < 0: q.negate()
    return (q.x, q.y, q.z, max(q.w, 1 / 32767))


def export(parts, seen, moving):
    groups = {}
    for name, obj in parts.items():
        groups.setdefault(moving.get(name, "body"), []).append(name)
    header, blob = {"parts": []}, b""
    for group, names in groups.items():
        index, verts, faces = {}, [], []
        for name in names:
            obj = parts[name]
            mesh = obj.data
            mesh.calc_loop_triangles()
            shader = obj.material_slots[0].material["look"]
            uv = mesh.uv_layers["atlas"].data
            normals = mesh.corner_normals
            for t in mesh.loop_triangles:
                if t.polygon_index not in seen[name]: continue
                corner = []
                for li in t.loops:
                    p, n, c = mesh.vertices[mesh.loops[li].vertex_index].co, normals[li].vector, uv[li].uv
                    key = (name, *(round(v, 3) for v in (*p, *n)), round(c[0], 5), round(c[1], 5))
                    if key not in index:
                        index[key] = len(verts)
                        verts.append((*p, *tangent_frame(n), c[0], c[1], *shader))
                    corner.append(index[key])
                if len(set(corner)) == 3: faces.append(corner)
        data = b"".join(struct.pack("<3f4h2f4B", *v[:3], *(round(max(-1, min(1, q)) * 32767) for q in v[3:7]), v[7], 1 - v[8],
                                    *(round(max(0, min(1, k)) * 255) for k in v[9:13])) for v in verts)
        wide = len(verts) > 65535
        order = np.array(faces, np.uint32 if wide else np.uint16).tobytes()
        order += b"\0" * (-len(order) % 4)
        low, high = np.min([v[:3] for v in verts], 0), np.max([v[:3] for v in verts], 0)
        header["parts"].append({"name": group, "vertices": len(verts), "indices": len(faces) * 3, "wide": wide, "at": len(blob),
                                "min": [round(float(x), 3) for x in low], "max": [round(float(x), 3) for x in high]})
        blob += data + order
        log(group, len(verts), "vertices", len(faces), "triangles")
    return header, blob


def main():
    device = __import__(NAME)
    reset()
    parts, leds = device.build()
    log("built", len(parts), "parts")
    seen = visible_faces(parts)
    log("visible", sum(map(len, seen.values())), "of", sum(len(o.data.polygons) for o in parts.values()))
    unwrap(parts, seen, device)
    cycles()
    world = bpy.data.worlds.new("room")
    bpy.context.scene.world = world
    world.use_nodes = True
    room = world.node_tree.nodes["Background"]
    room.inputs[0].default_value = (1, 1, 1, 1)

    # Roughness, metal, reflection, share of LED light: what the app's material needs besides the texture.
    for m in {s.material for o in parts.values() for s in o.material_slots}:
        b = m.node_tree.nodes["Principled BSDF"]
        metal = b.inputs["Metallic"].default_value
        m["look"] = (b.inputs["Roughness"].default_value, metal, b.inputs["Specular IOR Level"].default_value, 1.0)
        b.inputs["Metallic"].default_value = 0  # Metal has no colour of its own without reflections, the app adds them.

    if "header" not in args:
        # Light from everywhere, a little more from above: shows the depth and leaves the highlights to the app.
        ramp = world.node_tree.nodes.new("ShaderNodeValToRGB")
        geometry, split = world.node_tree.nodes.new("ShaderNodeTexCoord"), world.node_tree.nodes.new("ShaderNodeSeparateXYZ")
        half = world.node_tree.nodes.new("ShaderNodeMapRange")
        half.inputs[1].default_value, half.inputs[2].default_value = -1, 1
        links = world.node_tree.links
        links.new(geometry.outputs["Generated"], split.inputs[0])
        links.new(split.outputs["Z"], half.inputs[0])
        links.new(half.outputs[0], ramp.inputs[0])
        # The dark table below is what makes the edges of clear plastic visible.
        stops = ramp.color_ramp.elements
        stops[0].color, stops[1].color = (0.10, 0.10, 0.11, 1), (1.50, 1.49, 1.45, 1)
        stops.new(0.42).color = (0.22, 0.22, 0.23, 1)
        stops.new(0.60).color = (0.80, 0.80, 0.80, 1)
        across = world.node_tree.nodes.new("ShaderNodeMapRange")
        for k, v in enumerate((-1, 1, 1.3, 0.7), 1): across.inputs[k].default_value = v
        links.new(split.outputs["X"], across.inputs[0])
        links.new(across.outputs[0], room.inputs[1])
        links.new(ramp.outputs[0], room.inputs[0])
        a, b = bake(parts, LOOK, 90, 1), bake(parts, LOOK, 90, 2)
        look = smooth_noise(a, b)
        encoded = np.where(look <= 0.0031308, look * 12.92, 1.055 * np.maximum(look, 1e-6) ** (1 / 2.4) - 0.055)
        Image.fromarray((np.clip(encoded, 0, 1) * 255 + 0.5).astype(np.uint8)[::-1]).save(os.path.join(OUT, f"{NAME}_look.webp"), quality=93, method=6)
        log("look done, mean", look[look.sum(-1) > 0].mean())

    if "header" not in args and "look" not in args:
        for link_ in list(links): links.remove(link_)
        links.new(room.outputs[0], world.node_tree.nodes["World Output"].inputs[0])
        room.inputs[1].default_value = 0
        layers = []
        for i, lamp in enumerate(leds):
            for k, other in enumerate(leds): other.node_tree.nodes["Emission"].inputs["Strength"].default_value = 1000 if k == i else 0
            a, b = bake(parts, LIGHT, 110, 10 + i), bake(parts, LIGHT, 110, 30 + i)
            layers.append(smooth_noise(a, b, 1.5).mean(-1))
            log("led", i)
        # The square root keeps the faint far light. One scale for all, so that the LEDs stay equally strong.
        lit = np.stack(layers)
        main_part = lit[:, :int(device.ATLAS["rest"][1] / 2048 * LIGHT)]
        scale = float(np.percentile(main_part[main_part > 1e-3], 99.7))
        lit = (np.sqrt(np.clip(lit / scale, 0, 1)) * 255 + 0.5).astype(np.uint8)
        while len(lit) % 3: lit = np.concatenate([lit, np.zeros_like(lit[:1])])
        for k in range(0, len(lit), 3):
            Image.fromarray(np.moveaxis(lit[k:k + 3], 0, -1)[::-1]).save(os.path.join(OUT, f"{NAME}_led{k // 3}.webp"), quality=92, method=6)
        log("light scale", scale)

    header, blob = export(parts, seen, device.MOVING)
    header["leds"] = len(leds)
    head = json.dumps(header, separators=(",", ":")).encode()
    head += b" " * (-(len(head) + 8) % 4)
    open(os.path.join(OUT, f"{NAME}.mesh"), "wb").write(struct.pack("<4sI", b"EUM1", len(head)) + head + blob)
    log("written", {f: os.path.getsize(os.path.join(OUT, f)) for f in sorted(os.listdir(OUT)) if f.startswith(NAME)})


main()
