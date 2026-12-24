#!/usr/bin/env python3
"""Everything for the 3D view that does not come out of Blender: compiled materials and the light of the room.

    FILAMENT=<folder with bin/matc and bin/cmgen, same version as in gradle/libs.versions.toml> tools/models/assets.py"""
import os, struct, subprocess, tempfile
import numpy as np
from PIL import Image

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "../.."))
OUT = os.path.join(ROOT, "app/src/main/assets/models")
BIN = os.path.join(os.environ["FILAMENT"], "bin")

for name in ("device", "display"):
    subprocess.run([f"{BIN}/matc", "-p", "mobile", "-a", "opengl", "-V", "shadowReceiver,skinning,fog,vsm,ssr,stereo",
                    "-o", f"{OUT}/{name}.filamat", f"{ROOT}/app/src/main/materials/{name}.mat"], check=True)


def studio(w=1024, h=512):
    """Softboxes in a dark room, as seen by the devices: x right, y up, z towards the viewer."""
    u, v = np.meshgrid((np.arange(w) + 0.5) / w, (np.arange(h) + 0.5) / h)
    around, up = (u * 2 - 1) * np.pi, (0.5 - v) * np.pi
    d = np.stack([np.sin(around) * np.cos(up), np.sin(up), np.cos(around) * np.cos(up)], -1)
    image = np.zeros((h, w, 3), np.float32) + 0.055
    image += (0.10 * np.clip(d[..., 1], 0, 1) ** 0.7)[..., None] * np.array([0.9, 0.97, 1.1])

    def box(at, width, height, light, colour, edge=0.05, tilt=0.0):
        at = np.array(at, float) / np.linalg.norm(at)
        side = np.cross([0, 1, 0], at) if abs(at[1]) < 0.98 else np.array([1.0, 0, 0])
        side /= np.linalg.norm(side)
        top = np.cross(at, side)
        side, top = side * np.cos(tilt) + top * np.sin(tilt), top * np.cos(tilt) - side * np.sin(tilt)
        front = d @ at
        x, y = (d @ side) / np.maximum(front, 1e-3), (d @ top) / np.maximum(front, 1e-3)
        inside = np.clip((width - abs(x)) / edge, 0, 1) * np.clip((height - abs(y)) / edge, 0, 1) * (front > 0)
        falloff = 0.75 + 0.25 * np.clip(y / height, -1, 1)
        image[...] += (inside * inside * (3 - 2 * inside) * falloff * light)[..., None] * np.array(colour)

    box((-0.75, 0.80, 0.55), 0.62, 0.42, 5.5, (1.0, 0.985, 0.96), tilt=0.12)
    box((1.0, 0.25, 0.35), 0.16, 0.85, 3.2, (0.92, 0.97, 1.06))
    box((0.1, 0.75, -0.9), 1.1, 0.22, 4.0, (1.0, 1.0, 1.0))
    box((-0.9, -0.45, 0.5), 0.10, 0.6, 0.9, (1.0, 0.97, 0.93))
    return image


def write_hdr(path, image):
    big = image.max(-1)
    mantissa, exponent = np.frexp(big)
    scale = np.where(big > 1e-30, mantissa * 256 / np.maximum(big, 1e-30), 0)
    rgbe = np.concatenate([image * scale[..., None], (exponent + 128)[..., None]], -1).clip(0, 255).astype(np.uint8)
    h, w = big.shape
    with open(path, "wb") as f:
        f.write(f"#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y {h} +X {w}\n".encode())
        for row in rgbe:
            f.write(bytes([2, 2, w >> 8, w & 255]))
            for channel in range(4):
                for at in range(0, w, 128): f.write(bytes([128]) + row[at:at + 128, channel].tobytes())


with tempfile.TemporaryDirectory() as tmp:
    write_hdr(f"{tmp}/studio.hdr", studio())
    subprocess.run([f"{BIN}/cmgen", "-q", "--format=rgb32f", "--size=128", "--no-mirror", f"--deploy={tmp}/out", f"{tmp}/studio.hdr"], check=True)
    folder = f"{tmp}/out/studio"
    levels = sorted({int(f[1:f.index('_')]) for f in os.listdir(folder) if f.startswith("m") and f.endswith(".rgb32f")})
    with open(f"{OUT}/room.light", "wb") as f:
        f.write(struct.pack("<4sII", b"EUL1", 128, len(levels)))
        for level in levels:
            for face in ("px", "nx", "py", "ny", "pz", "nz"):
                data = Image.open(f"{folder}/m{level}_{face}.rgb32f").tobytes()  # Packed floats in a PNG
                assert len(data) == (128 >> level) ** 2 * 4, (level, face, len(data))
                f.write(data)
print({f: os.path.getsize(os.path.join(OUT, f)) for f in sorted(os.listdir(OUT))})
