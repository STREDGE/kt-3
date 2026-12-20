"""
The traps and objects of the 3D mode, modelled in Blender and exported for the game.

    /opt/bpyenv/bin/python tools/blender/objects.py [out.k3m] [--only saw,key] [--preview DIR]

Every model keeps the frame of the simpler mesh the game used to build for it (the same
origin, axes and outer size), so the game moves, turns and scales it as before: band-wide
hazards stretch across the band along z, the saw and the mace spin about z, the lever handle
turns about its hinge at the origin, and so on. Each is built in detail (bevels, rivets,
grips, worn rock), its ambient occlusion is baked by Cycles into the vertex colours, and it is
written to core/src/main/resources/models/objects.k3m under the game's name for it.
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import numpy as np
import bpy
import bmesh
from mathutils import Matrix, Vector

import k3m
from k3m import Lay, Mode, gmat
from heroes import G, GS, deform, paint, fbm3, vnoise3, finish, curve_tube, preview_materials

PI = math.pi
H = 4.0                      # half the band (Band.HALF)
ZW = H - 0.1                 # boards and gates stop a hair short of the rock
ROW7 = [-3.3, -2.2, -1.1, 0.0, 1.1, 2.2, 3.3]
ROW5 = [-3.2, -1.6, 0.0, 1.6, 3.2]
ROW3 = [-2.7, 0.0, 2.7]


def M(name, rgb, layer, rough=0.6, emis=0.0, metal=0.0, mode=Mode.NORMAL, uv='box', uvs=1.0, sway=(0.0, 1.0)):
    return gmat(name, rgb, layer, rough, emis, metal, mode, uv, uvs, sway)


# ------------------------------------------------------------------ building blocks in game space
def place(ob, at=(0, 0, 0), rx=0.0, ry=0.0, rz=0.0, s=(1, 1, 1)):
    """Bakes what the object has, then scales it, turns it about game z, x and y (in that
    order, all about the origin) and moves it to [at]."""
    k3m.apply_all(ob)
    ob.matrix_world = (Matrix.Translation(Vector(G(*at))) @ Matrix.Rotation(ry, 4, 'Z') @ Matrix.Rotation(rx, 4, 'X')
                       @ Matrix.Rotation(-rz, 4, 'Y') @ Matrix.Diagonal(Vector((*GS(*s), 1.0))))
    k3m.apply_all(ob)
    return ob


def cyl(name, r1, r2, a0, a1, m, seg=16, axis='y', at=(0, 0, 0), caps=True, bev=0.0, bseg=2):
    """A cylinder or cone from a0 (radius r1) to a1 (radius r2) along a game axis through [at]."""
    ob = k3m.cylinder(name, r1, r2, abs(a1 - a0), m, seg, caps=caps)
    if bev:
        k3m.bevel(ob, bev, bseg, 40)
    c = (a0 + a1) / 2
    if axis == 'y':
        return place(ob, (at[0], at[1] + c, at[2]))
    if axis == 'z':
        return place(ob, (at[0], at[1], at[2] + c), rx=PI / 2)
    return place(ob, (at[0] + c, at[1], at[2]), rz=-PI / 2)


def box(name, x0, y0, z0, x1, y1, z1, m, bev=0.0, seg=2, at=(0, 0, 0), rx=0.0, ry=0.0, rz=0.0):
    """A box from (x0, y0, z0) to (x1, y1, z1); turned (about the origin) and moved by [at]."""
    ob = k3m.cube(name, GS(x1 - x0, y1 - y0, z1 - z0), m)
    if bev:
        k3m.bevel(ob, bev, seg, 40)
    place(ob, ((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2))
    if rx or ry or rz or at != (0, 0, 0):
        place(ob, at, rx, ry, rz)
    return ob


def torus(name, R, r, m, seg=32, ring=10, at=(0, 0, 0), rx=0.0, ry=0.0, rz=0.0, s=(1, 1, 1)):
    """A ring round the game y axis (then turned and moved)."""
    return place(k3m.torus(name, R, r, m, seg, ring), at, rx, ry, rz, s)


def lathe(name, prof, m, seg=32, at=(0, 0, 0), rx=0.0, ry=0.0, rz=0.0, s=(1, 1, 1), **kw):
    """A surface turned round the game y axis: prof = [(radius, y), ...] from the bottom up."""
    return place(k3m.lathe(name, prof, m, seg, **kw), at, rx, ry, rz, s)


def sph(name, r, m, at=(0, 0, 0), s=(1, 1, 1), seg=16, rings=10):
    return place(k3m.sphere(name, r, m, seg, rings), at, s=s)


def prism(name, pts2, z0, z1, m, bev=0.0, seg=1, angle=30.0):
    """An outline in the game xy plane [(x, y), ...] pushed out from z0 to z1."""
    bm = bmesh.new()
    lo = [bm.verts.new(G(x, y, z0)) for x, y in pts2]
    hi = [bm.verts.new(G(x, y, z1)) for x, y in pts2]
    bm.faces.new(lo)
    bm.faces.new(list(reversed(hi)))
    n = len(pts2)
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((lo[i], lo[j], hi[j], hi[i]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = k3m.from_bm(name, bm, m, smooth=False)
    if bev:
        k3m.bevel(ob, bev, seg, angle)
    return place(ob)


def loop_tube(name, pts, r, m, seg=8):
    """A closed tube along a closed loop of game-space points (a chain link)."""
    bm = bmesh.new()
    P = [Vector(G(*p)) for p in pts]
    n = len(P)
    rings = []
    for k in range(n):
        t = (P[(k + 1) % n] - P[k - 1]).normalized()
        c = (P[(k + 1) % n] + P[k - 1]) * 0.5 - P[k]
        # the frame: one axis towards the loop's inside (in its plane), one across it
        up = t.cross(c).normalized() if c.length > 1e-9 else Vector((0, 1, 0))
        ax = up.cross(t).normalized()
        rings.append([bm.verts.new(P[k] + (ax * math.cos(2 * PI * s / seg) + up * math.sin(2 * PI * s / seg)) * r) for s in range(seg)])
    for k in range(n):
        a = rings[k]; b = rings[(k + 1) % n]
        for s in range(seg):
            bm.faces.new((a[s], a[(s + 1) % seg], b[(s + 1) % seg], b[s]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    return k3m.from_bm(name, bm, m)


def arc_band(name, r0, r1, y0, y1, a0, a1, m, n=4):
    """A curved block between radii r0..r1, heights y0..y1 and angles a0..a1 round the y axis."""
    bm = bmesh.new()
    V = []
    for i in range(n + 1):
        a = a0 + (a1 - a0) * i / n
        ca, sa = math.cos(a), math.sin(a)
        V.append([bm.verts.new(G(r * ca, y, r * sa)) for (r, y) in ((r0, y0), (r1, y0), (r1, y1), (r0, y1))])
    for i in range(n):
        for k in range(4):
            bm.faces.new((V[i][k], V[i][(k + 1) % 4], V[i + 1][(k + 1) % 4], V[i + 1][k]))
    bm.faces.new(V[0]); bm.faces.new(list(reversed(V[n])))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    return place(k3m.from_bm(name, bm, m, smooth=False))


def text(name, body, size, depth, m, at=(0, 0, 0), rx=0.0, ry=0.0, rz=0.0):
    """Stencilled letters (Blender's own font) as a mesh, facing game +z before turning."""
    cu = bpy.data.curves.new(name, 'FONT')
    cu.body = body; cu.size = size; cu.extrude = depth / 2; cu.align_x = 'CENTER'; cu.align_y = 'CENTER'
    cu.resolution_u = 3
    tob = k3m.link(bpy.data.objects.new(name + 'c', cu))
    # the font lies in Blender's XY plane: stand it up to face game +z (Blender -Y)
    tob.rotation_euler = (PI / 2, 0, 0)
    dg = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(tob.evaluated_get(dg))
    me.transform(tob.matrix_world)
    bpy.data.objects.remove(tob, do_unlink=True)
    ob = k3m.link(bpy.data.objects.new(name, me))
    k3m.set_mat(ob, m)
    return place(ob, at, rx, ry, rz)


def worn(ob, amount, freq, seed=0, up_keep=None):
    """Erodes a surface inwards with noise (rock, sandstone); [up_keep] keeps faces looking up flat."""
    def f(P, N):
        n = fbm3(P, freq, seed, 4)
        d = np.clip(n - 0.35, 0, 1) * amount
        if up_keep is not None:
            d = d * np.clip((up_keep - N[:, 1]) / 0.3, 0, 1)
        return P - N * d[:, None]
    return deform(ob, f)


def join(name, objs):
    return k3m.join(name, objs)


# ================================================================== the models
def saw():
    """Five toothed blades on one axle across the band; spins about z."""
    blade = M('sawblade', 0xD0D6DE, Lay.METAL, 0.18, metal=1.0)
    tipm = M('sawtip', 0x8A8E96, Lay.METAL, 0.3, metal=1.0)
    hubm = M('sawhub', 0x24262C, Lay.METAL, 0.35, metal=1.0)
    gold = M('sawcap', 0xE0A020, Lay.SMOOTH, 0.4, 0.1)
    boltm = M('sawbolt', 0x30343A, Lay.METAL, 0.4, metal=1.0)
    axm = M('sawaxle', 0x2A2C32, Lay.METAL, 0.35, metal=1.0)
    n = 26; st = 2 * PI / n
    out = []
    for k in range(n):
        a = k * st
        # a hooked tooth: a steep front up from the gullet, the tip, a long back down again
        for (r, f) in ((0.365, 0.0), (0.47, 0.16), (0.44, 0.55), (0.405, 0.84)):
            out.append((r * math.cos(a + f * st), r * math.sin(a + f * st)))
    parts = [cyl('axle', 0.07, 0.07, -H + 0.2, H - 0.2, axm, 16, 'z', bev=0.01)]
    for i, z in enumerate(ROW5):
        P = [prism('blade', out, z - 0.03, z + 0.03, blade, bev=0.007, seg=1, angle=60)]
        # hardened tips on every tooth
        for k in range(n):
            a = (k + 0.2) * st
            P.append(box('tip', -0.02, -0.016, z - 0.036, 0.02, 0.016, z + 0.036, tipm, at=(0.452 * math.cos(a), 0.452 * math.sin(a), 0), rz=a + 0.25))
        P.append(cyl('hub', 0.13, 0.13, z - 0.07, z + 0.07, hubm, 24, 'z', bev=0.012))
        P.append(cyl('cap', 0.05, 0.05, z - 0.078, z + 0.078, gold, 16, 'z', bev=0.008))
        for k in range(6):
            a = 2 * PI * k / 6
            P.append(cyl('bolt', 0.034, 0.034, z - 0.042, z + 0.042, boltm, 6, 'z', at=(0.24 * math.cos(a), 0.24 * math.sin(a), 0), bev=0.006, bseg=1))
        parts.append(place(join('bladeset', P), rz=i * 0.41))
    return finish(join('saw', parts), 4500, 30)


def mace():
    """The bob of a pendulum: a spiked, iron-banded log across the band; turns about z."""
    logm = M('macelog', 0x3A3C44, Lay.METAL, 0.35, metal=1.0)
    bandm = M('maceband', 0x26282E, Lay.METAL, 0.4, metal=1.0)
    spm = M('macespike', 0xB8BEC8, Lay.METAL, 0.2, metal=1.0)
    rivm = M('macerivet', 0x5A5E66, Lay.METAL, 0.3, metal=1.0)
    L = H - 0.3
    prof = [(0.0, -L - 0.03), (0.19, -L - 0.03), (0.215, -L)] + [(0.22, y) for y in np.linspace(-L + 0.1, L - 0.1, 36)] + [(0.215, L), (0.19, L + 0.03), (0.0, L + 0.03)]
    log = lathe('log', prof, logm, 28)
    # hammered iron: shallow dents all over
    deform(log, lambda P, N: P - N * (np.clip(fbm3(P, 11.0, 3) - 0.4, 0, 1) * 0.03)[:, None])
    parts = [place(log, rx=PI / 2)]
    for z in (-L, -L * 0.5, 0.0, L * 0.5, L):
        parts.append(cyl('band', 0.25, 0.25, z - 0.07, z + 0.07, bandm, 28, 'z', bev=0.015))
        for k in range(8):
            a = 2 * PI * k / 8 + 0.2
            parts.append(cyl('rivet', 0.022, 0.016, 0.25, 0.268, rivm, 6, 'y', at=(0, 0, 0)))
            place(parts[-1], (0, 0, z), rz=a)
    for r in range(9):
        z = -L + 0.3 + (2 * L - 0.6) * r / 8
        for k in range(6):
            a = 2 * PI * k / 6 + r * 0.52
            sp = join('spike', [cyl('cone', 0.07, 0.0, 0.17, 0.6, spm, 8, 'y'), cyl('collar', 0.095, 0.08, 0.15, 0.215, bandm, 10, 'y', bev=0.008, bseg=1)])
            parts.append(place(sp, (0, 0, z), rz=a))
    return finish(join('mace', parts), 4000, 32)


def rod():
    """The two rods a pendulum hangs on, from 0 down to -1 (the game scales them per pendulum)."""
    m = M('rod', 0x4A4C54, Lay.METAL, 0.3, metal=1.0)
    parts = [cyl('rod', 0.045, 0.045, -1.0, 0.0, m, 12, 'y', at=(0, 0, z)) for z in (-H + 0.5, H - 0.5)]
    return finish(join('rod', parts), 1000, 40)


def crate():
    """Eight wooden crates strapped together across the band (each 0.96 across)."""
    boards = [M('crateA', 0xA8784A, Lay.WOOD, 0.75), M('crateB', 0x9A6E44, Lay.WOOD, 0.75)]
    frame = M('crateframe', 0x7A5434, Lay.WOOD, 0.8)
    brace = M('cratebrace', 0x5E4230, Lay.WOOD, 0.8)
    iron = M('crateiron', 0x3A3C42, Lay.METAL, 0.45, metal=0.9)
    strap = M('cratestrap', 0x26282C, Lay.METAL, 0.5, metal=0.8)
    nail = M('cratenail', 0x6A6C70, Lay.METAL, 0.4, metal=1.0)
    parts = []
    h = 0.48; t = 0.075; e = h - t / 2
    for k in range(8):
        z = -3.5 + k
        C = []
        bm_ = boards[1] if k % 3 == 1 else boards[0]
        C.append(box('core', -0.452, -0.452, -0.452, 0.452, 0.452, 0.452, bm_))
        # the frame along all twelve edges
        for a in (-1, 1):
            for b in (-1, 1):
                C.append(box('fx', -h, a * e - t / 2, b * e - t / 2, h, a * e + t / 2, b * e + t / 2, frame, bev=0.012, seg=1))
                C.append(box('fy', a * e - t / 2, -h + t, b * e - t / 2, a * e + t / 2, h - t, b * e + t / 2, frame, bev=0.012, seg=1))
                C.append(box('fz', a * e - t / 2, b * e - t / 2, -h + t, a * e + t / 2, b * e + t / 2, h - t, frame, bev=0.012, seg=1))
        # boards on the long faces and the lid, with gaps between them
        inner = h - t
        for s in (-1, 1):
            for j in range(4):
                y0 = -inner + j * (2 * inner / 4) + 0.006; y1 = y0 + 2 * inner / 4 - 0.012
                C.append(box('board', s * 0.452 - 0.012, y0, -inner, s * 0.452 + 0.012, y1, inner, bm_))
            # the diagonal brace, nailed at both ends
            dd = 1 if (k + (s > 0)) % 2 == 0 else -1
            C.append(box('brace', -0.013, -0.05, -0.56, 0.013, 0.05, 0.56, brace, bev=0.008, seg=1, at=(s * 0.468, 0, 0), rx=dd * PI / 4))
            for q in (-1, 1):
                C.append(cyl('nail', 0.012, 0.012, 0.0, 0.006, nail, 6, 'x', at=(s * 0.482, q * dd * -0.36, q * 0.36)))
        for j in range(4):
            x0 = -inner + j * (2 * inner / 4) + 0.006; x1 = x0 + 2 * inner / 4 - 0.012
            C.append(box('lid', x0, 0.44, -inner, x1, 0.464, inner, bm_))
        # iron caps on the eight corners
        for a in (-1, 1):
            for b in (-1, 1):
                for c in (-1, 1):
                    cx, cy, cz = a * (h - 0.05), b * (h - 0.05), c * (h - 0.05)
                    C.append(box('cap', cx - 0.06, cy - 0.06, cz - 0.06, cx + 0.06, cy + 0.06, cz + 0.06, iron))
        parts.append(place(join('crate', C), (0, 0, z), ry=(((k * 7) % 5) - 2) * 0.012))
    # two steel straps along the whole row on both long faces
    for y in (-0.25, 0.25):
        for s in (-1, 1):
            parts.append(box('strap', s * 0.5 - 0.012, y - 0.035, -3.99, s * 0.5 + 0.012, y + 0.035, 3.99, strap, bev=0.005, seg=1))
    return finish(join('crate', parts), 5000, 30)


def heavy():
    """A cast steel weight across the band, ribbed, with hazard stripes and its weight stencilled."""
    steel = M('heavy', 0x5C6470, Lay.METAL, 0.4, metal=0.95)
    rib = M('heavyrib', 0x464C56, Lay.METAL, 0.45, metal=0.95)
    yel = M('heavyyel', 0xE0B020, Lay.SMOOTH, 0.5)
    blk = M('heavyblk', 0x202226, Lay.SMOOTH, 0.5)
    boltm = M('heavybolt', 0x34383E, Lay.METAL, 0.35, metal=1.0)
    hz = H - 0.12
    parts = [box('block', -0.48, -0.48, -hz, 0.48, 0.48, hz, steel, bev=0.05, seg=3)]
    z = -hz + 0.4
    while z < hz - 0.2:
        parts.append(box('rib', -0.5, -0.5, z - 0.06, 0.5, 0.5, z + 0.06, rib, bev=0.015, seg=2))
        for s in (-1, 1):
            for y in (-0.3, 0.3):
                parts.append(cyl('bolt', 0.028, 0.028, 0.5 if s > 0 else -0.524, 0.524 if s > 0 else -0.5, boltm, 6, 'x', at=(0, y, z), bev=0.005, bseg=1))
        z += 0.9
    for s in (-1, 1):
        # a hazard panel low on each long face: slanted stripes in yellow and black
        w = 0.25; sl = 0.12
        for k in range(16):
            z0 = -2.0 + k * w
            pts = [(z0, -0.44), (z0 + w, -0.44), (z0 + w + sl, -0.28), (z0 + sl, -0.28)]
            st = prism('stripe', [(-p[0], p[1]) for p in pts], 0.0, 0.012, yel if k % 2 == 0 else blk)
            # (the prism lies in the xy plane: turn it so its x runs along the band on this face)
            parts.append(place(st, (s * 0.482, 0, 0), ry=s * PI / 2))
        # a yellow label plate with the weight on it
        # (between two ribs)
        parts.append(box('label', -0.006, 0.05, -0.68, 0.006, 0.24, 0.02, yel, bev=0.004, seg=1, at=(s * 0.486, 0, 0)))
        parts.append(text('tons', '10 T', 0.15, 0.006, blk, at=(s * 0.494, 0.145, -0.33), ry=s * PI / 2))
    return finish(join('heavy', parts), 4000, 30)


def lever_base():
    """The lever's housing on its base plate; the handle turns on the pin through it."""
    body = M('leverbody', 0x3A3E46, Lay.METAL, 0.4, metal=0.9)
    plate = M('leverplate', 0x2E3238, Lay.METAL, 0.45, metal=0.9)
    slot = M('leverslot', 0x111216, Lay.SMOOTH, 0.6)
    boltm = M('leverbolt', 0x8A8E98, Lay.METAL, 0.3, metal=1.0)
    mark = M('levermark', 0xE0B020, Lay.SMOOTH, 0.5)
    P = [box('housing', -0.24, 0.02, -0.28, 0.24, 0.22, 0.28, body, bev=0.05, seg=3),
         box('plate', -0.3, 0.0, -0.32, 0.3, 0.04, 0.32, plate, bev=0.012, seg=2),
         box('slot', -0.19, 0.205, -0.045, 0.19, 0.224, 0.045, slot, bev=0.004, seg=1)]
    for sx in (-1, 1):
        for sz in (-1, 1):
            P.append(cyl('bolt', 0.022, 0.022, 0.04, 0.058, boltm, 6, 'y', at=(sx * 0.265, 0, sz * 0.285), bev=0.004, bseg=1))
        # arrows either side of the slot: which way is on
        P.append(prism('arrow', [(sx * 0.2, 0.0), (sx * 0.12, 0.05), (sx * 0.12, -0.05)], 0.0, 0.004, mark))
        place(P[-1], (0, 0.222, 0.1), rx=-PI / 2)
    # the hinge pin through the housing (the handle turns on it)
    P.append(cyl('pin', 0.03, 0.03, -0.295, 0.295, boltm, 12, 'z', at=(0, 0.096, 0), bev=0.006))
    return finish(join('leverBase', P), 2500, 30)


def lever_handle():
    """The handle: a hub on the hinge at the origin, a steel rod, a ribbed grip and a red knob."""
    rodm = M('leverrod', 0x8A8E98, Lay.METAL, 0.25, metal=1.0)
    grip = M('levergrip', 0x1E2024, Lay.SMOOTH, 0.7)
    ball = M('leverball', 0xE03A3A, Lay.SMOOTH, 0.3, 0.05)
    P = [cyl('hub', 0.055, 0.055, -0.05, 0.05, rodm, 18, 'z', bev=0.01),
         cyl('rod', 0.035, 0.03, 0.0, 0.52, rodm, 12, 'y')]
    P.append(cyl('grip', 0.036, 0.036, 0.3, 0.5, grip, 14, 'y', bev=0.008))
    for k in range(5):
        P.append(torus('rib', 0.037, 0.007, grip, 16, 6, at=(0, 0.32 + k * 0.04, 0)))
    P.append(sph('ball', 0.08, ball, (0, 0.58, 0), seg=28, rings=16))
    return finish(join('leverHandle', P), 3000, 40)


def button_base():
    """A steel ring the button sits in, bolted down."""
    m = M('btnbase', 0x3A3E46, Lay.METAL, 0.4, metal=0.9)
    dark = M('btnrecess', 0x16181C, Lay.SMOOTH, 0.6)
    boltm = M('btnbolt', 0x8A8E98, Lay.METAL, 0.3, metal=1.0)
    P = [lathe('base', [(0.0, 0.0), (0.36, 0.0), (0.36, 0.03), (0.35, 0.065), (0.335, 0.08), (0.265, 0.08), (0.256, 0.072), (0.0, 0.072)], m, 48)]
    P.append(cyl('recess', 0.256, 0.256, 0.068, 0.074, dark, 48, 'y'))
    for k in range(8):
        a = 2 * PI * k / 8 + PI / 8
        P.append(cyl('bolt', 0.019, 0.019, 0.07, 0.09, boltm, 6, 'y', at=(0.3 * math.cos(a), 0, 0.3 * math.sin(a)), bev=0.004, bseg=1))
    return finish(join('buttonBase', P), 2500, 30)


def button_cap():
    """The button itself, domed; the game tints it the colour of its channel."""
    m = M('btncap', 0xFFFFFF, Lay.SMOOTH, 0.25, 0.15)
    P = [lathe('cap', [(0.0, 0.0), (0.24, 0.0), (0.24, 0.07), (0.236, 0.092), (0.222, 0.108), (0.19, 0.117), (0.12, 0.122), (0.0, 0.124)], m, 48)]
    P.append(torus('ridge', 0.15, 0.006, m, 48, 6, at=(0, 0.12, 0), s=(1, 0.5, 1)))
    return finish(join('buttonCap', P), 1500, 35)


def fan_blade(m):
    """One twisted blade along +x (root 0.06, tip 0.42)."""
    bm = bmesh.new()
    nx, nc = 10, 6
    rows = []
    for i in range(nx + 1):
        t = i / nx
        x = 0.06 + 0.36 * t
        chord = 0.1 + 0.07 * math.sin(PI * min(1.0, t * 1.15)) - 0.02 * t
        pitch = 0.62 - 0.32 * t
        row = []
        for j in range(nc + 1):
            u = j / nc * 2 - 1
            zc = u * chord / 2
            yc = 0.012 * (1 - u * u) - 0.004 * u          # a little camber
            y = yc * math.cos(pitch) - zc * math.sin(pitch)
            z = yc * math.sin(pitch) + zc * math.cos(pitch)
            row.append(bm.verts.new(G(x, y, z)))
        rows.append(row)
    for i in range(nx):
        for j in range(nc):
            bm.faces.new((rows[i][j], rows[i][j + 1], rows[i + 1][j + 1], rows[i + 1][j]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = k3m.from_bm('fanblade', bm, m)
    k3m.solidify(ob, 0.01, 0.0)
    return place(ob)


def fan_blades():
    """Five twisted blades round a hub with a spinner (horizontal, spinning about y)."""
    bl = M('fanblade', 0x9AA0AA, Lay.METAL, 0.3, metal=1.0)
    hubm = M('fanhub', 0x2A2C32, Lay.METAL, 0.35, metal=1.0)
    P = [place(fan_blade(bl), ry=2 * PI * k / 5) for k in range(5)]
    P.append(cyl('hub', 0.08, 0.08, -0.04, 0.05, hubm, 24, 'y', bev=0.01))
    P.append(lathe('spinner', [(0.07, 0.05), (0.062, 0.072), (0.04, 0.092), (0.0, 0.1)], hubm, 24))
    return finish(join('fanBlades', P), 3000, 40)


def key():
    """A golden key in the xy plane: a filigree bow with a jewel, a collar, the shaft and its bit."""
    gold = M('key', 0xFFC43D, Lay.METAL, 0.22, 0.08, 1.0)
    jewel = M('keyjewel', 0x3AD0FF, Lay.ICE, 0.1, 0.4, 0.0, Mode.CORE)
    P = [torus('bow', 0.12, 0.03, gold, 48, 12, at=(-0.16, 0, 0), rx=PI / 2)]
    for k in range(4):
        a = PI / 4 + k * PI / 2
        P.append(torus('leaf', 0.045, 0.011, gold, 28, 8, at=(-0.16 + 0.052 * math.cos(a), 0.052 * math.sin(a), 0), rx=PI / 2))
    P.append(sph('jewel', 0.032, jewel, (-0.16, 0, 0), s=(1, 1, 0.7), seg=16, rings=10))
    P.append(cyl('shaft', 0.026, 0.026, -0.05, 0.3, gold, 16, 'x', bev=0.004))
    for x in (-0.035, -0.005):
        P.append(torus('collar', 0.033, 0.011, gold, 24, 8, at=(x, 0, 0), rz=PI / 2))
    P.append(sph('tip', 0.027, gold, (0.3, 0, 0), seg=16, rings=8))
    P.append(box('bit1', 0.17, -0.13, -0.022, 0.225, -0.015, 0.022, gold, bev=0.007, seg=2))
    P.append(box('bit2', 0.245, -0.095, -0.022, 0.29, -0.015, 0.022, gold, bev=0.007, seg=2))
    P.append(box('notch', 0.19, -0.1, -0.024, 0.205, -0.07, 0.024, M('keydark', 0x7A5A10, Lay.METAL, 0.4, 0.0, 1.0)))
    return finish(join('key', P), 3000, 35)


def gem():
    """A brilliant-cut crystal that lights from inside (the game tints it per element)."""
    m = M('gem', 0xFFFFFF, Lay.ICE, 0.1, 0.3, 0.0, Mode.CORE)
    n = 10
    bm = bmesh.new()

    def ring(r, y, off):
        return [bm.verts.new(G(r * math.cos(2 * PI * (i + off) / n), y, r * math.sin(2 * PI * (i + off) / n))) for i in range(n)]

    def band(A, B):
        """A is offset half a step from B: triangles zig-zag between them."""
        for i in range(n):
            bm.faces.new((B[i], B[(i + 1) % n], A[i]))
            bm.faces.new((A[i], B[(i + 1) % n], A[(i + 1) % n]))

    tip = bm.verts.new(G(0, -0.26, 0))
    pav = ring(0.11, -0.13, 0.5)
    g0 = ring(0.2, 0.0, 0.0)
    g1 = ring(0.2, 0.03, 0.0)
    star = ring(0.168, 0.088, 0.5)
    table = ring(0.115, 0.128, 0.0)
    for i in range(n):
        bm.faces.new((tip, pav[(i + 1) % n], pav[i]))
    band(pav, g0)
    for i in range(n):
        bm.faces.new((g0[i], g0[(i + 1) % n], g1[(i + 1) % n], g1[i]))
    band(star, g1)
    band(star, table)
    bm.faces.new(table)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = k3m.from_bm('gem', bm, m, smooth=False)
    return finish(place(ob), 500, 5)


def drone():
    """A hunter drone: an armoured ball under four guarded rotors, one red eye forward (+x)."""
    hull = M('dronehull', 0x4A4E58, Lay.METAL, 0.3, metal=1.0)
    dark = M('dronedark', 0x202228, Lay.METAL, 0.35, metal=1.0)
    armm = M('dronearm', 0x2A2C32, Lay.METAL, 0.35, metal=1.0)
    prop = M('droneprop', 0x9AA0AA, Lay.METAL, 0.2, metal=1.0)
    eye = M('droneeye', 0xFF3040, Lay.SMOOTH, 0.2, 1.0, 0.0, Mode.UNLIT)
    glass = M('droneglass', 0x101418, Lay.SMOOTH, 0.08)
    P = [sph('hull', 0.24, hull, s=(1, 0.88, 1), seg=40, rings=24)]
    P.append(torus('belt', 0.243, 0.028, dark, 48, 8))
    for y in (-0.12, 0.12):
        P.append(torus('seam', 0.198, 0.007, dark, 48, 5, at=(0, y, 0)))
    P.append(cyl('hatch', 0.085, 0.075, 0.19, 0.226, dark, 20, 'y', bev=0.008))
    for k in range(4):
        a = 2 * PI * k / 4 + PI / 4
        ca, sa = math.cos(a), math.sin(a)
        P.append(box('arm', 0.15, -0.022, -0.03, 0.42, 0.022, 0.03, armm, bev=0.01, seg=2, at=(0, 0.12, 0), ry=-a))
        mx, mz = ca * 0.43, sa * 0.43
        P.append(cyl('motor', 0.034, 0.03, 0.085, 0.165, armm, 14, 'y', at=(mx, 0, mz), bev=0.006))
        P.append(torus('guard', 0.14, 0.016, armm, 40, 6, at=(mx, 0.14, mz)))
        for q in range(2):
            P.append(box('strut', -0.14, -0.006, -0.006, 0.14, 0.006, 0.006, armm, at=(mx, 0.14, mz), ry=q * PI / 2 + a))
        bl = box('blade', -0.125, -0.004, -0.018, 0.125, 0.004, 0.018, prop, bev=0.003, seg=1)
        P.append(place(bl, (mx, 0.172, mz), rx=0.0, ry=a * 2.3))
    P.append(torus('bezel', 0.07, 0.016, dark, 28, 6, at=(0.196, 0.03, 0), rz=PI / 2))
    P.append(sph('eye', 0.062, eye, (0.2, 0.03, 0), seg=20, rings=12))
    P.append(sph('dome', 0.09, glass, (0, -0.19, 0), seg=20, rings=12))
    for k in range(3):
        a = 2 * PI * k / 3
        ca, sa = math.cos(a), math.sin(a)
        pts = [(ca * 0.1, -0.15, sa * 0.1), (ca * 0.135, -0.22, sa * 0.135), (ca * 0.12, -0.29, sa * 0.12), (ca * 0.075, -0.33, sa * 0.075)]
        P.append(curve_tube('claw', pts, 0.02, prop, 8, radii=[0.022, 0.018, 0.012, 0.004]))
    return finish(join('drone', P), 4000, 35)


def mine():
    """One floor mine: a bolted base, a ribbed dome, a hazard ring and the trigger."""
    base = M('minebase', 0x3A3C42, Lay.METAL, 0.4, metal=0.9)
    dome = M('minedome', 0x55585E, Lay.METAL, 0.4, metal=0.9)
    yel = M('mineyel', 0xE0B020, Lay.SMOOTH, 0.5)
    blk = M('mineblk', 0x1A1A1C, Lay.SMOOTH, 0.5)
    btn = M('minebtn', 0x2A1414, Lay.SMOOTH, 0.3)
    red = M('minelight', 0xFF3030, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    boltm = M('minebolt', 0x8A8E98, Lay.METAL, 0.3, metal=1.0)
    P = [lathe('base', [(0.0, 0.0), (0.3, 0.0), (0.3, 0.045), (0.285, 0.07), (0.0, 0.07)], base, 48)]
    P.append(lathe('dome', [(0.205, 0.07), (0.2, 0.1), (0.18, 0.135), (0.14, 0.17), (0.09, 0.195), (0.05, 0.205), (0.0, 0.208)], dome, 40))
    for k in range(8):
        a = 2 * PI * k / 8
        rib = prism('rib', [(0.212, 0.07), (0.214, 0.104), (0.19, 0.143), (0.148, 0.178), (0.095, 0.203), (0.085, 0.19), (0.13, 0.16),
                            (0.17, 0.125), (0.192, 0.09), (0.192, 0.07)], -0.012, 0.012, dome, bev=0.004)
        P.append(place(rib, ry=-a))
        P.append(cyl('bolt', 0.016, 0.016, 0.068, 0.084, boltm, 6, 'y', at=(0.25 * math.cos(a + PI / 8), 0, 0.25 * math.sin(a + PI / 8))))
    for k in range(16):
        a0 = 2 * PI * k / 16
        P.append(arc_band('hz', 0.296, 0.306, 0.012, 0.04, a0, a0 + 2 * PI / 16, yel if k % 2 == 0 else blk, 3))
    P.append(cyl('guard', 0.065, 0.065, 0.19, 0.215, base, 20, 'y', bev=0.006))
    P.append(sph('trigger', 0.042, btn, (0, 0.218, 0), seg=16, rings=10))
    P.append(sph('light', 0.016, red, (0.1, 0.19, 0.1), seg=10, rings=6))
    return finish(join('mine', P), 2500, 35)


def mine_wire():
    """The cable between neighbouring mines: unit length along +z (the game scales it per span)."""
    m = M('minewire', 0x2E3036, Lay.METAL, 0.45, metal=0.9)
    return finish(cyl('wire', 0.014, 0.014, 0.0, 1.0, m, 8, 'z', at=(0, 0.014, 0)), 200, 50)


def banner():
    """A checkpoint banner hung from its left edge, with folds and a swallowtail (it sways in the game)."""
    m = M('banner', 0xFFFFFF, Lay.SKIN, 0.85, 0.0, 0.0, Mode.SWAY, uv='swayx', uvs=1.0, sway=(0.0, 0.62))
    nx, ny = 24, 10
    bm = bmesh.new()
    rows = []
    for j in range(ny + 1):
        row = []
        for i in range(nx + 1):
            u = i / nx; v = j / ny
            h = 0.36 - u * 0.06
            sm = min(1.0, max(0.0, (u - 0.72) / 0.28)); sm = sm * sm * (3 - 2 * sm)
            x = u * 0.62 - 0.12 * (1 - abs(2 * v - 1)) * sm
            y = -v * h
            z = 0.014 * math.sin(u * 3.2 * PI + v * 0.8) * u + 0.006 * math.sin(v * 2 * PI + u * 5)
            row.append(bm.verts.new(G(x, y, z)))
        rows.append(row)
    for j in range(ny):
        for i in range(nx):
            bm.faces.new((rows[j][i], rows[j][i + 1], rows[j + 1][i + 1], rows[j + 1][i]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = k3m.from_bm('banner', bm, m)
    k3m.solidify(ob, 0.004, 0.0)
    P = [place(ob), cyl('sleeve', 0.012, 0.012, -0.362, 0.0, m, 10, 'y', at=(0, 0, 0))]
    return finish(join('banner', P), 2500)


def faller():
    """A worn rock shelf with stalactites under it, that falls (its top-left corner at the origin)."""
    rock = M('fallrock', 0x7C7468, Lay.ROCK, 0.9)
    sta = M('fallsta', 0x8C8478, Lay.ROCK, 0.9)
    hz = H - 0.15
    slab = k3m.cube('slab', GS(0.92, 0.2, 2 * hz), rock)
    k3m.bevel(slab, 0.05, 2, 40)
    k3m.remesh(slab, 0.05)
    place(slab, (0.5, -0.1, 0))
    worn(slab, 0.09, 7.0, 5, up_keep=0.7)
    P = [slab]
    for k, z in enumerate(ROW7):
        big = k % 2 == 1
        for (x, zz, r, ln, sd) in ((0.5 + (0.0 if big else 0.14), z, 0.26 if big else 0.17, 0.78 if big else 0.5, k),
                                   (0.28, z + 0.3, 0.09, 0.32, k + 20)):
            prof = [(0.0, -ln)] + [(r * (t ** 0.85) * (1.0 - 0.15 * math.sin(t * 9)), -ln * (1 - t)) for t in np.linspace(0.08, 1.0, 9)]
            s_ = lathe('sta', prof, sta, 14, at=(x, -0.16, zz))
            worn(s_, 0.03, 18.0, sd)
            P.append(s_)
    return finish(join('faller', P), 3500)


def sentry_head():
    """An aimed gun's head: it rides a rail across the band (along z), barrel along +x."""
    sleeve = M('sentrysleeve', 0x3A3E46, Lay.METAL, 0.35, metal=0.95)
    armor = M('sentryarmor', 0x5A606A, Lay.METAL, 0.3, metal=0.95)
    dark = M('sentrydark', 0x2E3238, Lay.METAL, 0.35, metal=1.0)
    barrel = M('sentrybarrel', 0x26282E, Lay.METAL, 0.3, metal=1.0)
    eye = M('sentryeye', 0xFF3040, Lay.SMOOTH, 0.2, 1.0, 0.0, Mode.UNLIT)
    glass = M('sentryglass', 0x0C0E12, Lay.SMOOTH, 0.06)
    stripe = M('sentrystripe', 0xE0B020, Lay.SMOOTH, 0.5)
    P = [cyl('sleeve', 0.19, 0.19, -0.32, 0.32, sleeve, 28, 'z', bev=0.01)]
    for s in (-1, 1):
        P.append(cyl('ring', 0.22, 0.22, s * 0.3 - 0.035, s * 0.3 + 0.035, dark, 28, 'z', bev=0.012))
    P.append(sph('head', 0.255, armor, seg=40, rings=24))
    P.append(torus('ridge', 0.252, 0.022, dark, 48, 8, rx=PI / 2))
    P.append(torus('stripe', 0.245, 0.012, stripe, 48, 6, at=(-0.05, 0, 0), rz=PI / 2))
    # the barrel: a shroud, cooling rings, the tube and a slotted muzzle brake
    P.append(box('shroud', 0.12, -0.105, -0.105, 0.33, 0.105, 0.105, dark, bev=0.03, seg=2))
    P.append(cyl('barrel', 0.08, 0.068, 0.3, 0.64, barrel, 16, 'x', bev=0.004))
    for k in range(4):
        x = 0.36 + k * 0.05
        P.append(cyl('fin', 0.098, 0.098, x - 0.008, x + 0.008, dark, 16, 'x', bev=0.003, bseg=1))
    brake = cyl('brake', 0.1, 0.1, 0.6, 0.69, barrel, 16, 'x', bev=0.008)
    cut = box('cut', 0.62, -0.2, -0.025, 0.67, 0.2, 0.025, None)
    k3m.boolean(brake, cut)
    k3m.apply_all(brake); k3m.remove(cut)
    P.append(brake)
    P.append(cyl('bore', 0.05, 0.05, 0.66, 0.692, M('sentrybore', 0x060708, Lay.SMOOTH, 0.9), 12, 'x'))
    # the sensor box over the barrel with the red eye behind glass
    P.append(box('sensor', 0.02, 0.15, -0.085, 0.25, 0.265, 0.085, armor, bev=0.02, seg=2))
    P.append(cyl('lens', 0.048, 0.048, 0.245, 0.258, glass, 16, 'x', at=(0, 0.207, 0)))
    P.append(sph('eye', 0.03, eye, (0.252, 0.207, 0), seg=12, rings=8))
    P.append(cyl('antenna', 0.008, 0.006, 0.2, 0.42, dark, 6, 'y', at=(-0.12, 0, 0.08)))
    P.append(sph('antball', 0.016, eye, (-0.12, 0.425, 0.08), seg=10, rings=6))
    return finish(join('sentryHead', P), 4000, 32)


def rocket():
    """A homing rocket, nose along +x."""
    body = M('rocketbody', 0xE8E8EC, Lay.METAL, 0.3, metal=0.6)
    red = M('rocketred', 0xD03030, Lay.SMOOTH, 0.35)
    finm = M('rocketfin', 0x404248, Lay.METAL, 0.4, metal=0.9)
    noz = M('rocketnozzle', 0x2A2A2E, Lay.METAL, 0.45, metal=1.0)
    glow = M('rocketglow', 0xFFB040, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    P = [lathe('body', [(0.0, -0.3), (0.1, -0.3), (0.1, 0.18)], body, 24, rz=-PI / 2, cap_top=False)]
    nose = [(0.1 * max(0.0, 1 - t ** 1.7) ** 0.62, 0.18 + 0.21 * t) for t in np.linspace(0.0, 1.0, 9)]
    nose[-1] = (0.0, 0.39)
    P.append(lathe('nose', nose, red, 24, rz=-PI / 2, cap_bottom=False))
    P.append(cyl('band', 0.103, 0.103, -0.06, 0.0, red, 24, 'x'))
    for k in range(4):
        f = prism('fin', [(-0.33, 0.07), (-0.17, 0.07), (-0.235, 0.195), (-0.335, 0.205)], -0.011, 0.011, finm, bev=0.004)
        P.append(place(f, rx=PI / 2 * k + PI / 4))
    P.append(lathe('nozzle', [(0.07, -0.3), (0.074, -0.33), (0.088, -0.38), (0.078, -0.38), (0.064, -0.33), (0.06, -0.31)], noz, 20, rz=-PI / 2,
                   cap_top=False, cap_bottom=False))
    P.append(cyl('flame', 0.058, 0.058, -0.318, -0.31, glow, 16, 'x'))
    return finish(join('rocket', P), 3000, 35)


def arm():
    """Three steel arms along +x across the band (the game stretches them per hazard)."""
    m = M('arm', 0x3E4048, Lay.METAL, 0.35, metal=1.0)
    dark = M('armgroove', 0x26282E, Lay.METAL, 0.4, metal=1.0)
    P = []
    for z in ROW3:
        P.append(box('beam', 0.0, -0.06, z - 0.07, 1.0, 0.06, z + 0.07, m, bev=0.016, seg=2))
        for s in (-1, 1):
            P.append(box('groove', 0.03, -0.016, z + s * 0.071 - 0.003, 0.97, 0.016, z + s * 0.071 + 0.003, dark))
    return finish(join('arm', P), 1500, 30)


def coil():
    """Five springs across the band on one bolted plate (the game squeezes them in y)."""
    steel = M('coil', 0xC8CCD4, Lay.METAL, 0.25, metal=1.0)
    plate = M('coilplate', 0x3A3E46, Lay.METAL, 0.4, metal=0.9)
    boltm = M('coilbolt', 0x8A8E98, Lay.METAL, 0.3, metal=1.0)
    P = []
    for z in ROW5:
        pts = []
        N = 72
        for k in range(N + 1):
            t = k / N
            a = t * 5.0 * 2 * PI
            # closed ends: the pitch eases off over the first and last half turn
            f = 0.06 * t / 0.1 if t < 0.1 else (0.94 + 0.06 * (t - 0.9) / 0.1 if t > 0.9 else 0.06 + 0.88 * (t - 0.1) / 0.8)
            pts.append((0.22 * math.cos(a), 0.075 + 0.3 * f, 0.22 * math.sin(a) + z))
        P.append(curve_tube('spring', pts, 0.03, steel, 8))
        P.append(cyl('seat', 0.26, 0.26, 0.05, 0.065, plate, 28, 'y', at=(0, 0, z), bev=0.005, bseg=1))
    P.append(box('plate', -0.36, 0.0, -H + 0.2, 0.36, 0.05, H - 0.2, plate, bev=0.012, seg=2))
    for z in np.arange(-H + 0.45, H - 0.3, 0.8):
        for s in (-1, 1):
            P.append(cyl('bolt', 0.02, 0.02, 0.05, 0.066, boltm, 6, 'y', at=(s * 0.31, 0, float(z))))
    return finish(join('coil', P), 4000, 40)


def spring_pad():
    """The pad on top of the springs, rubber with grip ridges and white rings over each spring."""
    pad = M('pad', 0xFF8A5D, Lay.SMOOTH, 0.35, 0.1)
    rid = M('padgrip', 0xE07448, Lay.SMOOTH, 0.5, 0.05)
    white = M('padmark', 0xFFFFFF, Lay.SMOOTH, 0.3, 0.3)
    hz = H - 0.15
    P = [box('pad', -0.42, 0.0, -hz, 0.42, 0.07, hz, pad, bev=0.025, seg=3)]
    z = -hz + 0.2
    while z < hz - 0.1:
        if min(abs(z - r) for r in ROW5) > 0.22:
            P.append(box('ridge', -0.36, 0.068, z - 0.018, 0.36, 0.08, z + 0.018, rid, bev=0.005, seg=1))
        z += 0.2
    for z in ROW5:
        P.append(lathe('mark', [(0.1, 0.07), (0.16, 0.07), (0.16, 0.076), (0.1, 0.076), (0.1, 0.07)], white, 40, at=(0, 0, z),
                       cap_top=False, cap_bottom=False))
    return finish(join('springPad', P), 3000, 35)


def trap_spikes():
    """The pop-up spikes of a trap: sharpened four-sided spikes in collars on a plate across the band."""
    sp = M('spike', 0x8A8E98, Lay.METAL, 0.25, metal=1.0)
    tipm = M('spiketip', 0xC8CED8, Lay.METAL, 0.15, metal=1.0)
    plate = M('spikeplate', 0x3A3C42, Lay.METAL, 0.45, metal=0.9)
    P = [box('plate', -0.45, -0.05, -H + 0.1, 0.45, 0.0, H - 0.1, plate, bev=0.01, seg=2)]
    for iz in range(9):
        for ix in range(3):
            x = -0.3 + ix * 0.3
            z = -3.6 + iz * 0.9 + (0.45 if (ix == 1 and iz != 8) else 0.0)
            s1 = cyl('spike', 0.1, 0.032, 0.0, 0.5, sp, 4, 'y')
            s2 = cyl('tip', 0.032, 0.0, 0.5, 0.72, tipm, 4, 'y')
            c = cyl('collar', 0.115, 0.115, -0.01, 0.035, plate, 8, 'y', bev=0.008, bseg=1)
            P.append(place(join('sp', [s1, s2, c]), (x, 0, z), ry=PI / 4 + (ix * 7 + iz * 3) % 5 * 0.1))
    return finish(join('trapSpikes', P), 4000, 30)


def crumble():
    """A crumbling block: worn sandstone across the band, in eight cracked blocks."""
    sand = [M('sand', 0xB89A74, Lay.BRICK, 0.9), M('sand2', 0xAC8E68, Lay.BRICK, 0.9)]
    P = []
    zs = np.linspace(-H, H, 9)
    for k in range(8):
        b = k3m.cube('stone', GS(0.99, 0.99, zs[k + 1] - zs[k] - 0.02), sand[k % 2])
        k3m.bevel(b, 0.05, 2, 40)
        k3m.remesh(b, 0.045)
        place(b, (0, 0, (zs[k] + zs[k + 1]) / 2))
        worn(b, 0.07, 6.0, k + 3)

        def cracks(Pp, N, seed=k):
            n = vnoise3(Pp, 3.2, seed + 50)
            line = np.exp(-((n - 0.5) / 0.018) ** 2)
            pit = np.clip((fbm3(Pp, 14.0, seed + 70) - 0.62) * 4, 0, 1)
            d = np.clip(1 - 0.75 * line - 0.35 * pit, 0.2, 1)
            return np.stack([d, d * 0.97, d * 0.93], 1)
        paint(b, cracks)
        P.append(b)
    return finish(join('crumble', P), 3000)


def lock():
    """A lock block: brass across the band with raised bands, rivets and keyhole plates on both faces."""
    brass = M('brass', 0xD8A840, Lay.METAL, 0.3, metal=1.0)
    brass2 = M('brassdark', 0x9A7428, Lay.METAL, 0.35, metal=1.0)
    hole = M('keyhole', 0x1A1410, Lay.SMOOTH, 0.6)
    P = [box('block', -0.48, -0.48, -H, 0.48, 0.48, H, brass, bev=0.05, seg=3)]
    for z in (-2.6, 0.0, 2.6):
        P.append(box('band', -0.5, -0.5, z - 0.09, 0.5, 0.5, z + 0.09, brass2, bev=0.016, seg=2))
        for s in (-1, 1):
            for y in (-0.32, 0.0, 0.32):
                P.append(sph('rivet', 0.022, brass, (s * 0.5, y, z), s=(0.6, 1, 1), seg=10, rings=6))
        for x in (-0.3, 0.0, 0.3):
            P.append(sph('rivet', 0.022, brass, (x, 0.5, z), s=(1, 0.6, 1), seg=10, rings=6))
    for s in (-1, 1):
        for z in (-1.3, 1.3):
            P.append(box('plate', -0.014, -0.27, -0.18, 0.014, 0.27, 0.18, brass2, bev=0.012, seg=2, at=(s * 0.485, 0, z)))
            P.append(cyl('hole', 0.07, 0.07, -0.006, 0.006, hole, 20, 'x', at=(s * 0.5, 0.08, z)))
            P.append(box('slot', -0.006, -0.16, -0.032, 0.006, 0.06, 0.032, hole, at=(s * 0.5, 0, z)))
            for y in (-0.22, 0.22):
                P.append(cyl('screw', 0.018, 0.018, -0.006, 0.006, brass, 8, 'x', at=(s * 0.501, y, z)))
    return finish(join('lock', P), 3500, 32)


def emitter_head():
    """The turning emitter of a sweeping laser: a finned blade across the band with one lens slit."""
    body = M('emitter', 0x5A606A, Lay.METAL, 0.3, metal=1.0)
    fin = M('emitterfin', 0x2A2D33, Lay.METAL, 0.35, metal=1.0)
    lens = M('emitterlens', 0xFF3B5C, Lay.SMOOTH, 0.2, 1.0, 0.0, Mode.UNLIT)
    zw = ZW - 0.08
    P = [box('blade', 0.0, -0.1, -zw, 0.42, 0.1, zw, body, bev=0.03, seg=3)]
    P.append(cyl('drum', 0.11, 0.11, -zw, zw, fin, 24, 'z', bev=0.012))
    for k in range(-5, 6):
        P.append(box('fin', 0.02, -0.13, k * 0.7 - 0.04, 0.44, 0.13, k * 0.7 + 0.04, fin, bev=0.012, seg=2))
    P.append(box('lens', 0.41, -0.04, -zw + 0.06, 0.437, 0.04, zw - 0.06, lens, bev=0.006, seg=1))
    for y in (-0.05, 0.05):
        P.append(box('frame', 0.4, y - 0.008, -zw + 0.04, 0.44, y + 0.008, zw - 0.04, fin, bev=0.003, seg=1))
    return finish(join('emitterHead', P), 3500, 30)


def chain_link():
    """One link of the chain: long axis x, the ring in the xy plane."""
    m = M('chain', 0xB8BEC8, Lay.METAL, 0.28, metal=1.0)
    a = 0.039; R = 0.065
    pts = []
    for k in range(8):
        t = k / 8
        ang = -PI / 2 + PI * (t + 1 / 16)
        pts.append((a + R * math.cos(ang), R * math.sin(ang), 0.0))
    for k in range(8):
        t = k / 8
        ang = PI / 2 + PI * (t + 1 / 16)
        pts.append((-a + R * math.cos(ang), R * math.sin(ang), 0.0))
    return finish(loop_tube('link', pts, 0.022, m, 8), 400)


# Budgets (triangles) are for things that come in dozens on the big levels (crumbling blocks,
# crates, saws): a few thousand each, the baked textures carry the fine detail.
BUILD = [
    ('saw', saw), ('mace', mace), ('rod', rod), ('crate', crate), ('heavy', heavy),
    ('leverBase', lever_base), ('leverHandle', lever_handle), ('buttonBase', button_base), ('buttonCap', button_cap),
    ('fanBlades', fan_blades), ('key', key), ('gem', gem), ('drone', drone), ('mine', mine), ('mineWire', mine_wire),
    ('banner', banner), ('faller', faller), ('sentryHead', sentry_head), ('rocket', rocket), ('arm', arm),
    ('coil', coil), ('springPad', spring_pad), ('trapSpikes', trap_spikes), ('crumble', crumble), ('lock', lock),
    ('emitterHead', emitter_head), ('chainLink', chain_link),
]


def preview(ob, path):
    """A quick look in Cycles (the game's materials as plain shaders)."""
    sc = bpy.context.scene
    if 'tint' not in ob.data.attributes:
        paint(ob, lambda P, N: np.ones((len(P), 3)))
    preview_materials()
    bb = np.array([ob.matrix_world @ Vector(c) for c in ob.bound_box])
    c = Vector(bb.mean(0)); ext = float(np.max(bb.max(0) - bb.min(0)))
    cam = bpy.data.cameras.new('cam'); cam.lens = 50
    co = k3m.link(bpy.data.objects.new('cam', cam))
    d = Vector(G(0.55, 0.45, 1.0)).normalized()
    co.location = c + d * ext * 1.9
    co.rotation_euler = (c - co.location).to_track_quat('-Z', 'Y').to_euler()
    sc.camera = co
    sun = bpy.data.lights.new('sun', 'SUN'); sun.energy = 3.0
    so = k3m.link(bpy.data.objects.new('sun', sun)); so.rotation_euler = (math.radians(50), 0, math.radians(30))
    bg = next(n for n in sc.world.node_tree.nodes if n.bl_idname == 'ShaderNodeBackground')
    bg.inputs['Color'].default_value = (0.35, 0.4, 0.5, 1)
    sc.render.resolution_x = 360; sc.render.resolution_y = 360
    sc.cycles.samples = 16
    sc.render.filepath = path
    bpy.ops.render.render(write_still=True)
    for o in (co, so):
        bpy.data.objects.remove(o, do_unlink=True)


def main(argv):
    out = 'core/src/main/resources/models/objects.k3m'
    only = None; pdir = None
    rest = []
    i = 0
    while i < len(argv):
        if argv[i] == '--only':
            only = argv[i + 1].split(','); i += 2
        elif argv[i] == '--preview':
            pdir = argv[i + 1]; i += 2
        else:
            rest.append(argv[i]); i += 1
    if rest:
        out = rest[0]
    meshes = []
    for name, fn in BUILD:
        if only and name not in only:
            continue
        k3m.reset()
        ob = fn()
        k3m.bake_ao([ob], samples=48, dist=0.22)
        a = k3m.arrays(ob)
        meshes.append((name, a, (0.0, 0.0, 0.0)))
        print('%-12s %s' % (name, k3m.stats(meshes[-1:])), flush=True)
        if pdir:
            os.makedirs(pdir, exist_ok=True)
            preview(ob, os.path.join(pdir, 'obj_%s.png' % name))
    os.makedirs(os.path.dirname(out) or '.', exist_ok=True)
    k3m.write(out, meshes)
    print('wrote', out, k3m.stats(meshes))


if __name__ == '__main__':
    args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else sys.argv[1:]
    main(args)
