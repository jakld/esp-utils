"""Helpers for building the devices in Blender: millimetres, front or top towards +z."""
import math, os
import bpy, bmesh
from mathutils import Matrix, Vector
from mathutils.bvhtree import BVHTree

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
FONT = os.path.join(ROOT, "app/src/main/res/font/space_grotesk_bold.ttf")


def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)


# Shapes

def rounded(w, h, r, seg=10, at=(0, 0)):
    """Outline of a rectangle with round corners, counterclockwise. r = h / 2 gives a stadium."""
    r = min(r, w / 2 - 1e-4, h / 2 - 1e-4)
    out = []
    for cx, cy, start in ((w / 2 - r, h / 2 - r, 0), (-w / 2 + r, h / 2 - r, 90), (-w / 2 + r, -h / 2 + r, 180), (w / 2 - r, -h / 2 + r, 270)):
        for i in range(seg + 1):
            a = math.radians(start + 90 * i / seg)
            out.append((at[0] + cx + r * math.cos(a), at[1] + cy + r * math.sin(a)))
    return out


def circle(r, seg=64, at=(0, 0)):
    return [(at[0] + r * math.cos(2 * math.pi * i / seg), at[1] + r * math.sin(2 * math.pi * i / seg)) for i in range(seg)]


def link(name, mesh, material=None):
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.scene.collection.objects.link(obj)
    if material: mesh.materials.append(material)
    return obj


def loft(name, loops, material=None, closed=False):
    """Skin over outlines [(points, z), …] with the same number of points. closed: a ring, else both ends get a lid."""
    n = len(loops[0][0])
    verts = [(x, y, z) for points, z in loops for x, y in points]
    faces = []
    for k in range(len(loops) - (0 if closed else 1)):
        a, b = k * n, (k + 1) % len(loops) * n
        faces += [(a + i, a + (i + 1) % n, b + (i + 1) % n, b + i) for i in range(n)]
    if not closed: faces += [tuple(reversed(range(n))), tuple(range((len(loops) - 1) * n, len(loops) * n))]
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(verts, [], faces)
    bm = bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(mesh)
    bm.free()
    return link(name, mesh, material)


def prism(name, points, z0, z1, material=None, bevel=0.0):
    obj = loft(name, [(points, min(z0, z1)), (points, max(z0, z1))], material)
    if bevel: soften(obj, bevel)
    return obj


def box(name, size, at, material=None, bevel=0.0, r=0.0):
    w, d, h = size
    points = rounded(w, d, r, 5) if r else [(w / 2, d / 2), (-w / 2, d / 2), (-w / 2, -d / 2), (w / 2, -d / 2)]
    obj = prism(name, [(x + at[0], y + at[1]) for x, y in points], at[2] - h / 2, at[2] + h / 2, material, bevel)
    return obj


def cylinder(name, r, z0, z1, at=(0, 0), material=None, bevel=0.0, seg=48):
    return prism(name, circle(r, seg, at), z0, z1, material, bevel)


def turned(name, profile, at=(0, 0), material=None, seg=96):
    """Body of revolution from [(radius, z), …], bottom to top."""
    return loft(name, [(circle(max(r, 0.01), seg, at), z) for r, z in profile], material)


def wire(name, points, r, material=None):
    """A cable through the points, softly bent."""
    curve = bpy.data.curves.new(name, "CURVE")
    curve.dimensions, curve.bevel_depth, curve.bevel_resolution, curve.resolution_u = "3D", r, 3, 8
    line = curve.splines.new("BEZIER")
    line.bezier_points.add(len(points) - 1)
    for point, at in zip(line.bezier_points, points): point.co, point.handle_left_type, point.handle_right_type = at, "AUTO", "AUTO"
    obj = bpy.data.objects.new(name, curve)
    bpy.context.collection.objects.link(obj)
    mesh = bpy.data.meshes.new_from_object(obj.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    bpy.data.objects.remove(obj)
    return link(name, mesh, material)


def text(name, body, size, at, material, depth=0.05, rotate=0.0, align="CENTER"):
    curve = bpy.data.curves.new(name, "FONT")
    curve.font = bpy.data.fonts.load(FONT, check_existing=True)
    curve.body, curve.size, curve.extrude = body, size, depth
    curve.align_x, curve.align_y = align, "CENTER"
    curve.resolution_u = 3
    obj = bpy.data.objects.new(name, curve)
    bpy.context.scene.collection.objects.link(obj)
    obj.matrix_world = Matrix.Translation(at) @ Matrix.Rotation(rotate, 4, "Z")
    mesh = bpy.data.meshes.new_from_object(obj.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    mesh.transform(obj.matrix_world)
    bpy.data.objects.remove(obj)
    mesh.materials.clear()
    return link(name, mesh, material)


def move(obj, matrix):
    obj.data.transform(matrix)
    if matrix.determinant() < 0: obj.data.flip_normals()
    return obj


def onto_side(obj, x, y, angle):
    """Takes something built lying flat around the origin and puts it on a wall: its +z then points to `angle`."""
    out = Matrix.Rotation(angle, 4, "Z") @ Matrix.Rotation(math.pi / 2, 4, "Y") @ Matrix.Rotation(math.pi / 2, 4, "Z")
    return move(obj, Matrix.Translation((x, y, 0)) @ out)


def soften(obj, width, segments=2, angle=40):
    m = obj.modifiers.new("bevel", "BEVEL")
    m.width, m.segments, m.limit_method, m.angle_limit = width, segments, "ANGLE", math.radians(angle)
    m.harden_normals = False


def apply(obj):
    mesh = bpy.data.meshes.new_from_object(obj.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    old = obj.data
    obj.modifiers.clear()
    obj.data = mesh
    bpy.data.meshes.remove(old)
    return obj


def cut(obj, tools, operation="DIFFERENCE"):
    for tool in tools:
        apply(tool)
        m = obj.modifiers.new("cut", "BOOLEAN")
        m.operation, m.object, m.solver = operation, tool, "EXACT"
        apply(obj)
        bpy.data.objects.remove(tool)
    return obj


def smooth(obj, angle=32):
    """Rounds the shading except across real edges."""
    bm = bmesh.new()
    bm.from_mesh(obj.data)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
    for face in bm.faces: face.smooth = True
    for edge in bm.edges:
        edge.smooth = len(edge.link_faces) == 2 and edge.calc_face_angle(0) < math.radians(angle)
    bm.to_mesh(obj.data)
    bm.free()


# Materials

def material(name, color=(0.8, 0.8, 0.8), rough=0.5, metal=0.0, clear=0.0, haze=0.0, ior=1.5, image=None, spec=0.5):
    """clear: share of light that goes through, haze: of that the milky part."""
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nodes, links = m.node_tree.nodes, m.node_tree.links
    b = nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*color, 1)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    b.inputs["IOR"].default_value = ior
    b.inputs["Specular IOR Level"].default_value = spec
    b.inputs["Transmission Weight"].default_value = clear
    if image:
        t = nodes.new("ShaderNodeTexImage")
        t.image = bpy.data.images.load(image)
        where = nodes.new("ShaderNodeUVMap")
        where.uv_map = "picture"
        links.new(where.outputs["UV"], t.inputs["Vector"])
        links.new(t.outputs["Color"], b.inputs["Base Color"])
    if haze:
        through, back = nodes.new("ShaderNodeBsdfTranslucent"), nodes.new("ShaderNodeBsdfDiffuse")
        both, mix = nodes.new("ShaderNodeMixShader"), nodes.new("ShaderNodeMixShader")
        for n in (through, back): n.inputs["Color"].default_value = (*color, 1)
        both.inputs[0].default_value = 0.45
        links.new(through.outputs[0], both.inputs[1])
        links.new(back.outputs[0], both.inputs[2])
        mix.inputs[0].default_value = haze
        links.new(b.outputs[0], mix.inputs[1])
        links.new(both.outputs[0], mix.inputs[2])
        links.new(mix.outputs[0], nodes["Material Output"].inputs["Surface"])
    return m


def glow(name):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nodes = m.node_tree.nodes
    nodes.clear()
    e, o = nodes.new("ShaderNodeEmission"), nodes.new("ShaderNodeOutputMaterial")
    e.inputs["Strength"].default_value = 0
    m.node_tree.links.new(e.outputs[0], o.inputs["Surface"])
    return m


# Light, camera and pictures

def studio(strength=1.0, dark=0.02):
    """Two large softboxes and a faint room. The app builds the same light, see environment.py."""
    w = bpy.data.worlds.new("room")
    bpy.context.scene.world = w
    w.use_nodes = True
    w.node_tree.nodes["Background"].inputs[0].default_value = (dark, dark, dark * 1.1, 1)
    w.node_tree.nodes["Background"].inputs[1].default_value = 1
    lamps = []
    for name, at, size, power in (("key", (-90, 70, 190), 130, 1.0), ("fill", (150, -60, 110), 110, 0.35), ("rim", (0, 210, 40), 120, 0.5)):
        lamp = bpy.data.lights.new(name, "AREA")
        lamp.size, lamp.energy = size, power * strength * 260000
        obj = bpy.data.objects.new(name, lamp)
        bpy.context.scene.collection.objects.link(obj)
        obj.location = at
        obj.rotation_euler = (-Vector(at)).to_track_quat("-Z", "Y").to_euler()
        lamps.append(obj)
    return lamps


def cycles(samples=64):
    s = bpy.context.scene
    s.render.engine = "CYCLES"
    c = s.cycles
    c.device, c.samples, c.use_denoising, c.use_adaptive_sampling = "CPU", samples, False, True  # Debian builds without a denoiser.
    c.max_bounces, c.transmission_bounces, c.transparent_max_bounces, c.diffuse_bounces, c.glossy_bounces = 14, 12, 8, 5, 6
    c.caustics_refractive = c.caustics_reflective = True
    c.blur_glossy = 1.0
    c.sample_clamp_indirect = 8
    s.view_settings.view_transform = "AgX"
    s.render.threads_mode, s.render.threads = "FIXED", 10


def picture(path, eye, target=(0, 0, 0), up=(0, 1, 0), fov=22, size=(900, 600)):
    s = bpy.context.scene
    cam = bpy.data.cameras.new("cam")
    cam.angle, cam.clip_end = math.radians(fov), 5000
    obj = bpy.data.objects.new("cam", cam)
    s.collection.objects.link(obj)
    z = (Vector(eye) - Vector(target)).normalized()
    x = Vector(up).cross(z).normalized()
    y = z.cross(x)
    obj.matrix_world = Matrix((x, y, z)).transposed().to_4x4()
    obj.matrix_world.translation = eye
    s.camera = obj
    s.render.resolution_x, s.render.resolution_y = size
    s.render.filepath = path
    bpy.ops.render.render(write_still=True)
    bpy.data.objects.remove(obj)
