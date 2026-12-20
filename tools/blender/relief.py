"""
The rock relief of the 3D levels, made in Blender: tileable height fields that World3 carves
the back cliff and the outer cliff face with (real geometry, not only shading).

    /opt/bpyenv/bin/python tools/blender/relief.py [out.bin] [--preview DIR]

Maps (N x N samples over one period, values 0..1; the game tiles them):
  0 strata  - layered rock: hard beds stand out, soft ones are worn back, cut by joints
  1 lumps   - weathered rock: rounded bosses between deep cracks (Blender's ridged multifractal)
  2 columns - basalt: six-sided columns standing out by different amounts, dark joints between

Blender's own noise (mathutils.noise) makes the rock; it is made seamless by blending each
sample with its copies one period away (variance kept), the cells of the columns and joints
are laid out periodically. With --preview each map is rendered in Cycles as a lit rock tile.

Written to core/src/main/resources/models/relief.bin:
    u32 magic 'K3RL', u16 N, u16 count, then count maps of N*N u16 (row-major, v down).
"""
import math
import os
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import numpy as np
import bpy
from mathutils import Vector, noise

N = 128


def grid():
    u = (np.arange(N) + 0.5) / N
    return np.meshgrid(u, u)          # U across, V down


def sample(fn, U, V):
    out = np.empty(U.shape, np.float64)
    for j in range(U.shape[0]):
        for i in range(U.shape[1]):
            out[j, i] = fn(U[j, i], V[j, i])
    return out


def seamless(fn, U, V):
    """fn made periodic in u and v (period 1): four copies blended, the spread put back."""
    a = sample(fn, U, V); b = sample(fn, U - 1.0, V); c = sample(fn, U, V - 1.0); d = sample(fn, U - 1.0, V - 1.0)
    wa = (1 - U) * (1 - V); wb = U * (1 - V); wc = (1 - U) * V; wd = U * V
    mean = (a.mean() + b.mean() + c.mean() + d.mean()) / 4
    mix = a * wa + b * wb + c * wc + d * wd
    norm = np.sqrt(wa * wa + wb * wb + wc * wc + wd * wd)
    return mean + (mix - mean) / norm


def periodic_cells(U, V, n, seed, hexed=True, jitter=0.35):
    """Voronoi cells laid out periodically: nearest and second nearest distance, nearest cell id."""
    R = np.random.RandomState(seed)
    pts = []
    for j in range(n):
        for i in range(n):
            x = (i + (0.5 if (hexed and j % 2) else 0.0) + 0.5 + R.uniform(-jitter, jitter)) / n
            y = (j + 0.5 + R.uniform(-jitter, jitter)) / n
            pts.append((x % 1.0, y % 1.0))
    P = np.array(pts)
    d1 = np.full(U.shape, 9.0); d2 = np.full(U.shape, 9.0); idx = np.zeros(U.shape, np.int32)
    for k, (px, py) in enumerate(P):
        dx = np.abs(U - px); dx = np.minimum(dx, 1 - dx)
        dy = np.abs(V - py); dy = np.minimum(dy, 1 - dy)
        d = np.sqrt(dx * dx + dy * dy)
        closer = d < d1
        d2 = np.where(closer, d1, np.minimum(d2, d))
        idx = np.where(closer, k, idx)
        d1 = np.where(closer, d, d1)
    return d1, d2, idx, len(P)


def norm01(a):
    a = a - a.min()
    return a / max(a.max(), 1e-9)


def blur(a, r=1):
    """A light periodic blur (softens the joints like weathering)."""
    out = a.copy()
    for _ in range(r):
        out = (out * 4 + np.roll(out, 1, 0) + np.roll(out, -1, 0) + np.roll(out, 1, 1) + np.roll(out, -1, 1)) / 8
    return out


def strata():
    U, V = grid()
    # the beds wander up and down a little and pinch out
    warp = seamless(lambda u, v: noise.fractal(Vector((u * 2.2, v * 2.2, 3.1)), 0.8, 2.0, 3, noise_basis='PERLIN_NEW'), U, V)
    beds = 11
    t = V * beds + (warp - 0.5) * 0.9
    k = np.floor(t); f = t - k
    # each bed: a hard rounded face with a sharp worn notch under it; some beds stand out more
    hard = np.array([0.35 + 0.65 * ((math.sin(q * 12.9898) * 43758.5453) % 1.0) for q in range(beds + 3)])
    reach = hard[(k.astype(int) % beds)]
    along = seamless(lambda u, v: noise.noise(Vector((u * 3.0, v * 1.0, 7.7)), noise_basis='PERLIN_NEW'), U, V)
    face = np.sin(np.clip(f / 0.82, 0, 1) * math.pi) ** 0.6
    notch = np.where(f > 0.82, (f - 0.82) / 0.18, 0.0)
    out_ = face * reach * (0.75 + 0.5 * (along - 0.5)) * (1 - notch)
    # small roughness and the joints that cut the beds
    rough = seamless(lambda u, v: noise.fractal(Vector((u * 9.0, v * 9.0, 1.3)), 0.6, 2.1, 4, noise_basis='PERLIN_NEW'), U, V)
    d1, d2, _, _ = periodic_cells(U * np.array(1.0), V, 5, 11, hexed=False, jitter=0.45)
    joint = np.exp(-((d2 - d1) * N / 2.2) ** 2)
    h = out_ + (rough - 0.5) * 0.22 - joint * 0.35
    # back cliff: 1 = worn deep into the rock, 0 = stands out
    return blur(1.0 - norm01(h), 1)


def lumps():
    U, V = grid()
    ridged = seamless(lambda u, v: noise.ridged_multi_fractal(Vector((u * 3.0, v * 3.0, 5.5)), 0.9, 2.1, 5, 1.0, 2.0, noise_basis='PERLIN_NEW'), U, V)
    soft = seamless(lambda u, v: noise.fractal(Vector((u * 2.0, v * 2.0, 9.4)), 0.7, 2.0, 4, noise_basis='PERLIN_NEW'), U, V)
    d1, d2, _, _ = periodic_cells(U, V, 6, 23, hexed=True, jitter=0.4)
    crack = np.exp(-((d2 - d1) * N / 2.6) ** 2)
    boss = np.clip(d2 - d1, 0, None) ** 0.5
    h = 0.45 * norm01(ridged) + 0.35 * norm01(soft) + 0.3 * norm01(boss) - 0.32 * crack
    # cliff face: 1 = stands out towards the valley
    return blur(norm01(h), 1)


def columns():
    U, V = grid()
    d1, d2, idx, n = periodic_cells(U, V, 8, 37, hexed=True, jitter=0.12)
    R = np.random.RandomState(5)
    reach = R.uniform(0.35, 1.0, n)
    top = reach[idx]
    # faces of the columns are not flat: a slight dome and weathering
    wear = seamless(lambda u, v: noise.fractal(Vector((u * 7.0, v * 7.0, 2.2)), 0.6, 2.0, 3, noise_basis='PERLIN_NEW'), U, V)
    edge = np.clip((d2 - d1) * N / 3.0, 0, 1)
    h = top * (0.85 + 0.15 * edge) + (wear - 0.5) * 0.12
    h = h * (0.25 + 0.75 * edge ** 0.5)          # the joints go back into the rock
    return blur(norm01(h), 1)


def preview(h, path, title):
    """The map as a lit rock tile in Cycles (2x2 periods, so seams would show)."""
    import k3m
    k3m.reset()
    n = 160
    me = bpy.data.meshes.new('tile')
    vs = []; fs = []
    for j in range(n + 1):
        for i in range(n + 1):
            u = (i / n) * 2.0; v = (j / n) * 2.0
            x = (u % 1.0) * N; y = (v % 1.0) * N
            x0 = int(x) % N; y0 = int(y) % N; x1 = (x0 + 1) % N; y1 = (y0 + 1) % N
            fx = x - int(x); fy = y - int(y)
            z = (h[y0, x0] * (1 - fx) + h[y0, x1] * fx) * (1 - fy) + (h[y1, x0] * (1 - fx) + h[y1, x1] * fx) * fy
            vs.append((u * 3.0 - 3.0, -(v * 3.0 - 3.0), z * 0.35))
    for j in range(n):
        for i in range(n):
            a = j * (n + 1) + i
            fs.append((a, a + 1, a + n + 2, a + n + 1))
    me.from_pydata(vs, [], fs); me.update()
    ob = bpy.data.objects.new('tile', me)
    bpy.context.scene.collection.objects.link(ob)
    me.shade_smooth()
    mat = bpy.data.materials.new('rock'); mat.use_nodes = True
    mat.node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value = (0.5, 0.48, 0.45, 1)
    me.materials.append(mat)
    sc = bpy.context.scene
    cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam'))
    sc.collection.objects.link(cam); sc.camera = cam
    cam.location = (0, -7.5, 6.5); cam.rotation_euler = (math.radians(49), 0, 0)
    sun = bpy.data.objects.new('sun', bpy.data.lights.new('sun', 'SUN'))
    sun.data.energy = 4.0; sun.rotation_euler = (math.radians(55), math.radians(-35), math.radians(20))
    sc.collection.objects.link(sun)
    sc.render.engine = 'CYCLES'; sc.cycles.samples = 24; sc.cycles.device = 'CPU'
    sc.render.resolution_x = 640; sc.render.resolution_y = 480
    sc.render.filepath = path
    bpy.ops.render.render(write_still=True)
    print('preview', title, path)


def main(argv):
    out = 'core/src/main/resources/models/relief.bin'
    pdir = None; rest = []
    i = 0
    while i < len(argv):
        if argv[i] == '--preview':
            pdir = argv[i + 1]; i += 2
        else:
            rest.append(argv[i]); i += 1
    if rest:
        out = rest[0]
    maps = [('strata', strata()), ('lumps', lumps()), ('columns', columns())]
    os.makedirs(os.path.dirname(out) or '.', exist_ok=True)
    with open(out, 'wb') as f:
        f.write(struct.pack('<IHH', 0x4C52334B, N, len(maps)))
        for name, h in maps:
            q = np.clip(np.round(h * 65535), 0, 65535).astype('<u2')
            f.write(q.tobytes())
            # seams: the first and last rows/columns must meet like any two neighbours
            seam = max(np.abs(h[:, 0] - h[:, -1]).max(), np.abs(h[0, :] - h[-1, :]).max())
            step = max(np.abs(np.diff(h, axis=1)).max(), np.abs(np.diff(h, axis=0)).max())
            print('%-8s mean %.2f  seam %.3f  largest step %.3f' % (name, h.mean(), seam, step))
    print('wrote', out, '%d maps of %dx%d' % (len(maps), N, N))
    if pdir:
        os.makedirs(pdir, exist_ok=True)
        for name, h in maps:
            preview(h, os.path.join(pdir, 'relief_%s.png' % name), name)


if __name__ == '__main__':
    args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else sys.argv[1:]
    main(args)
