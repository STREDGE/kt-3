"""
The level kit of the 3D mode: the things a level is dressed with, modelled in Blender.

    /opt/bpyenv/bin/python tools/blender/kit.py [out.k3m] [--only crystals.0,tree.1] [--preview DIR]

World3 places these where it used to build its own simple shapes (the same spots, sizes and
rules, so nothing new stands in the way of play): crystals, mushrooms and grass on floors,
stalactites, vines, chains and cables under ceilings, growths, pipes and panels on the back
cliff, lamps and braziers, the posts, rails' lanterns, the fittings of machines, the exit arch,
trees, boulders and spires on the mountain tops and out in the valley.

Pieces drawn in white are tinted by the game (a world's accent colour, its rock colour); rock
pieces also take the world's rock texture. Each piece has its ambient occlusion baked against
the ground or wall it stands on. Written to core/src/main/resources/models/kit.k3m.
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
from k3m import Lay, Mode
from heroes import G, GS, deform, paint, fbm3, finish, curve_tube, blob, preview_materials
from objects import M, place, cyl, box, torus, lathe, sph, prism, loop_tube, worn, join, PI, H, ZW, ROW3, ROW5

WHITE = 0xFFFFFF


def rng(seed):
    return np.random.RandomState(seed)


def crystal(h, r, m, sides=6, tip=0.72):
    """One crystal standing on the origin: a prism with a pointed top (flat facets)."""
    return lathe('cr', [(0.0, 0.0), (r * 0.82, 0.0), (r, h * tip), (0.0, h)], m, sides, rx=0.0)


def rock_blob(r, seed, m, sub=3, flat=0.6, amount=0.35):
    """A lumpy stone of radius ~r resting on y=0."""
    ob = k3m.ico('stone', r, m, sub)
    place(ob, s=(1.0, flat, 0.9))
    deform(ob, lambda P, N: P * (1 + (fbm3(P / max(r, 1e-3), 1.6, seed, 4) - 0.5) * amount)[:, None])
    mn = min(v.co.z for v in ob.data.vertices)
    for v in ob.data.vertices:
        v.co.z -= mn + r * 0.08
    return ob


# ================================================================== floors
def crystals(seed, big=False):
    m = M('crystal', WHITE, Lay.ICE, 0.15, 0.35, 0.0, Mode.CORE)
    R = rng(seed)
    P = []
    n = 3 if big else 5
    for k in range(n):
        if big:
            ln = 0.55 - abs(k - 1) * 0.15; r = 0.08
            a = (k - 1) * 0.4; b = R.uniform(-0.15, 0.15); x = (k - 1) * 0.12; z = 0.0
        else:
            ln = R.uniform(0.22, 0.6); r = R.uniform(0.045, 0.085)
            a = R.uniform(-0.6, 0.6); b = R.uniform(-0.6, 0.6); x = R.uniform(-0.12, 0.12); z = R.uniform(-0.1, 0.1)
        c = crystal(ln, r, m, 6)
        place(c, (x, -0.02, z), rx=b, rz=a, ry=R.uniform(0, PI))
        P.append(c)
    return finish(join('crystals', P), 600, 8)


def mush_stems():
    m = M('mushstem', 0xE8E0D0, Lay.SKIN, 0.7, uv='smooth', uvs=3.0)
    P = []
    for k, (x, z, s) in enumerate(((0.0, 0.0, 1.0), (0.16, 0.1, 0.75), (-0.12, 0.14, 0.6))):
        prof = [(0.0, 0.0)] + [((0.032 - 0.008 * t + 0.01 * (1 - t) ** 3) * s, 0.22 * s * t) for t in np.linspace(0, 1, 7)]
        st = lathe('stem', prof, m, 10, cap_top=False)
        place(st, (x, 0, z), rz=(k - 1) * 0.15)
        P.append(st)
    return finish(join('mushStems', P), 200)


def mush_caps():
    m = M('mushcap', WHITE, Lay.SMOOTH, 0.5, 0.45, 0.0, Mode.CORE)
    dot = M('mushdot', 0xFFFFFF, Lay.SMOOTH, 0.4, 0.8, 0.0, Mode.UNLIT)
    P = []
    for k, (x, z, s) in enumerate(((0.0, 0.0, 1.0), (0.16, 0.1, 0.75), (-0.12, 0.14, 0.6))):
        prof = [(0.0, -0.005), (0.06 * s, 0.0), (0.12 * s, 0.004), (0.125 * s, 0.018 * s), (0.11 * s, 0.045 * s), (0.075 * s, 0.075 * s),
                (0.035 * s, 0.09 * s), (0.0, 0.094 * s)]
        cap = lathe('cap', prof, m, 16)
        place(cap, (x + math.sin((k - 1) * 0.15) * -0.22 * s, 0.215 * s, z), rz=(k - 1) * 0.15)
        P.append(cap)
        cx = x - math.sin((k - 1) * 0.15) * 0.22 * s
        for q in range(3):
            a = q * 2.1 + k
            P.append(sph('dot', 0.012 * s, dot, (cx + math.cos(a) * 0.06 * s, 0.215 * s + 0.072 * s, z + math.sin(a) * 0.06 * s), s=(1, 0.5, 1), seg=8, rings=4))
    return finish(join('mushCaps', P), 320)


def grass(seed=3, n=9):
    m = M('grass', 0x6AB858, Lay.SMOOTH, 0.8, 0.0, 0.0, Mode.SWAY, uv='sway', uvs=2.0, sway=(0.0, 0.36))
    R = rng(seed)
    bm = bmesh.new()
    for k in range(n):
        bx, bz = R.uniform(-0.28, 0.28), R.uniform(-0.22, 0.22)
        hgt = R.uniform(0.15, 0.37); rot = R.uniform(0, PI); lean = R.uniform(-0.08, 0.08)
        dx, dz = math.cos(rot) * 0.022, math.sin(rot) * 0.022
        prev = None
        for j in range(4):
            t = j / 3
            w = 1 - t * 0.85
            cx = bx + lean * t * t + math.sin(rot) * 0.03 * t * t; cz = bz - math.cos(rot) * 0.03 * t * t
            row = (bm.verts.new(G(cx - dx * w, hgt * t, cz - dz * w)), bm.verts.new(G(cx + dx * w, hgt * t, cz + dz * w)))
            if prev:
                bm.faces.new((prev[0], prev[1], row[1], row[0]))
            prev = row
    ob = k3m.from_bm('grass', bm, m)
    k3m.solidify(ob, 0.003)
    return finish(place(ob), 700)


def pebbles(seed):
    m = M('pebble', WHITE, Lay.ROCK, 0.9)
    R = rng(seed)
    P = []
    for k in range(4):
        r = R.uniform(0.04, 0.09)
        st = rock_blob(r, seed * 7 + k, m, 2, 0.55)
        place(st, (R.uniform(-0.2, 0.2), 0, R.uniform(-0.2, 0.2)), ry=R.uniform(0, PI))
        P.append(st)
    return finish(join('pebbles', P), 220, 50)


def scrap():
    iron = M('scrapiron', 0x5A4A40, Lay.METAL, 0.5, 0.0, 0.7)
    dark = M('scrapdark', 0x3A302A, Lay.METAL, 0.6, 0.0, 0.6)
    hot = M('ingot', 0xFF9A40, Lay.SMOOTH, 0.4, 0.6, 0.0, Mode.UNLIT)
    P = [box('plate', -0.22, 0.0, -0.12, 0.22, 0.16, 0.12, iron, bev=0.02, seg=2, ry=0.4)]
    P.append(box('ingot', -0.14, 0.16, -0.045, 0.14, 0.2, 0.045, hot, bev=0.012, seg=2, ry=0.4))
    gear = cyl('gear', 0.12, 0.12, -0.02, 0.02, dark, 16, 'z', bev=0.005, bseg=1)
    teeth = [box('tooth', 0.11, -0.02, -0.022, 0.15, 0.02, 0.022, dark, ry=0, rz=k * PI / 5) for k in range(10)]
    g = join('gear', [gear] + teeth)
    P.append(place(g, (0.16, 0.06, 0.2), rx=-1.2, ry=0.6))
    P.append(cyl('pipe', 0.045, 0.045, -0.2, 0.18, dark, 10, 'x', at=(-0.05, 0.045, 0.25), bev=0.006, bseg=1))
    return finish(join('scrap', P), 320, 35)


def barrel():
    wood = M('barrel', 0x4A3C34, Lay.METAL, 0.6, 0.0, 0.6)
    band = M('barrelband', 0x2A2420, Lay.METAL, 0.45, 0.0, 0.9)
    prof = [(0.0, 0.0), (0.15, 0.0)] + [(0.15 + 0.018 * math.sin(PI * t), 0.42 * t) for t in np.linspace(0.04, 0.96, 8)] + [(0.15, 0.42), (0.13, 0.43), (0.0, 0.43)]
    P = [lathe('barrel', prof, wood, 18)]
    for y in (0.06, 0.36):
        P.append(torus('band', 0.158 + 0.006, 0.012, band, 24, 5, at=(0, y, 0)))
    P.append(cyl('bung', 0.025, 0.025, 0.43, 0.44, band, 8, 'y', at=(0.07, 0, 0)))
    return finish(join('barrel', P), 320, 40)


def canister():
    steel = M('canister', 0x8A9AA4, Lay.METAL, 0.3, 0.0, 0.9)
    dark = M('candark', 0x3A444C, Lay.METAL, 0.4, 0.0, 0.9)
    prof = [(0.0, 0.0), (0.13, 0.0), (0.14, 0.015), (0.14, 0.34), (0.12, 0.39), (0.07, 0.42), (0.04, 0.425), (0.0, 0.425)]
    P = [lathe('can', prof, steel, 20)]
    P.append(cyl('valve', 0.025, 0.025, 0.42, 0.47, dark, 10, 'y'))
    P.append(torus('wheel', 0.04, 0.008, dark, 16, 5, at=(0, 0.47, 0)))
    P.append(torus('foot', 0.135, 0.012, dark, 24, 5, at=(0, 0.012, 0)))
    return finish(join('canister', P), 320, 40)


def canister_band():
    m = M('canband', WHITE, Lay.SMOOTH, 0.3, 0.7, 0.0, Mode.UNLIT)
    return finish(cyl('band', 0.145, 0.145, 0.18, 0.23, m, 20, 'y', caps=False), 100, 50)


# ================================================================== ceilings
def stalactite(seed):
    m = M('stal', WHITE, Lay.ROCK, 0.9)
    prof = [(0.0, -1.0), (0.02, -0.9), (0.05, -0.72), (0.085, -0.5), (0.12, -0.28), (0.15, -0.1), (0.17, 0.0)]
    st = lathe('stal', prof, m, 12, cap_top=True)
    worn(st, 0.03, 6.0, seed)
    deform(st, lambda P, N: P + np.stack([np.sin(P[:, 1] * 5 + seed) * 0.015, 0 * P[:, 1], np.cos(P[:, 1] * 4 + seed) * 0.012], 1))
    return finish(st, 300)


def stal_crystal():
    m = M('stalcr', WHITE, Lay.ICE, 0.15, 0.35, 0.0, Mode.CORE)
    c = crystal(1.0, 0.045, m, 6)
    return finish(place(c, rx=PI), 60, 8)


def vine(seed=5):
    m = M('vine', 0x3E7A3A, Lay.SMOOTH, 0.8, 0.0, 0.0, Mode.SWAY, uv='sway', uvs=2.0, sway=(0.0, -1.0))
    lf = M('vineleaf', 0x58A850, Lay.SMOOTH, 0.7, 0.0, 0.0, Mode.SWAY, uv='sway', uvs=2.0, sway=(0.0, -1.0))
    pts = [(math.sin(k * 1.3 + seed) * 0.05, -k / 8, math.cos(k * 0.9) * 0.02) for k in range(9)]
    P = [curve_tube('stem', pts, 0.018, m, 6, radii=[0.02 - 0.012 * k / 8 for k in range(9)])]
    for k in range(1, 9):
        x, y, z = pts[k]
        s = 1 if k % 2 == 0 else -1
        bm = bmesh.new()
        L, W = 0.13, 0.06
        vs = [bm.verts.new(G(x, y, z)), bm.verts.new(G(x + s * L * 0.5, y - 0.02, z + W)), bm.verts.new(G(x + s * L, y - 0.06, z + 0.01)),
              bm.verts.new(G(x + s * L * 0.5, y - 0.05, z - W * 0.6))]
        bm.faces.new(vs)
        lfob = k3m.from_bm('leaf', bm, lf)
        k3m.solidify(lfob, 0.004)
        P.append(place(lfob))
    return finish(join('vine', P), 340)


def chain():
    m = M('chainc', 0x3A3634, Lay.METAL, 0.45, 0.0, 0.9)
    P = []
    a, R = 0.03, 0.035
    for k in range(9):
        pts = []
        for q in range(6):
            ang = -PI / 2 + PI * (q + 0.5) / 6
            pts.append((R * math.cos(ang), a + R * math.sin(ang), 0.0))
        for q in range(6):
            ang = PI / 2 + PI * (q + 0.5) / 6
            pts.append((R * math.cos(ang), -a + R * math.sin(ang), 0.0))
        lk = loop_tube('link', [(p[1], p[0], 0) for p in pts], 0.011, m, 6)
        place(lk, (0, -0.06 - k * 0.105, 0), ry=(k % 2) * PI / 2, rz=PI / 2)
        P.append(lk)
    hook = curve_tube('hook', [(0, -0.98, 0), (0, -1.06, 0), (0.04, -1.1, 0), (0.07, -1.06, 0), (0.06, -1.02, 0)], 0.012, m, 6)
    P.append(hook)
    return finish(join('chain', P), 340, 40)


def cable():
    m = M('cable', 0x202428, Lay.SMOOTH, 0.6)
    P = []
    for k in range(3):
        a = k * 2 * PI / 3
        pts = []
        for i in range(13):
            t = i / 12
            z = -0.8 + 1.6 * t
            sag = 0.25 * 4 * t * (1 - t)
            pts.append((0.022 * math.cos(a + t * 9), -0.02 - sag + 0.022 * math.sin(a + t * 9), z))
        P.append(curve_tube('cable', pts, 0.014, m, 6))
    for z in (-0.8, 0.8):
        P.append(box('clamp', -0.05, -0.06, z - 0.03, 0.05, 0.0, z + 0.03, M('clamp', 0x3A3E46, Lay.METAL, 0.4, 0.0, 0.9), bev=0.01, seg=1))
    return finish(join('cable', P), 260)


# ================================================================== the back cliff (pieces point out along +z)
def wall_crystals():
    m = M('wallcr', WHITE, Lay.ICE, 0.15, 0.4, 0.0, Mode.CORE)
    R = rng(11)
    P = []
    for k in range(4):
        ln = 0.32 + R.uniform(0, 0.25); r = 0.06 + R.uniform(0, 0.02)
        c = crystal(ln, r, m, 6)
        place(c, ((k - 1.5) * 0.12, R.uniform(-0.15, 0.15), -0.03), rx=PI / 2 - 0.35 + R.uniform(-0.2, 0.2), rz=(k - 1.5) * 0.45)
        P.append(c)
    return finish(join('wallCrystals', P), 400, 8)


def pipe_valve():
    pipe = M('pipe', 0x6A4E3E, Lay.METAL, 0.45, 0.0, 0.8)
    red = M('valve', 0xB03A2A, Lay.METAL, 0.4, 0.0, 0.7)
    dark = M('pipedark', 0x3A2C24, Lay.METAL, 0.5, 0.0, 0.8)
    P = [cyl('pipe', 0.07, 0.07, -0.6, 0.6, pipe, 14, 'x', at=(0, 0, 0.15))]
    for x in (-0.45, 0.45):
        P.append(cyl('flange', 0.09, 0.09, x - 0.02, x + 0.02, dark, 14, 'x', at=(0, 0, 0.15), bev=0.005, bseg=1))
        P.append(box('bracket', x - 0.03, -0.09, 0.0, x + 0.03, 0.09, 0.08, dark, bev=0.008, seg=1))
    P.append(cyl('stem', 0.025, 0.025, 0.2, 0.27, dark, 8, 'z'))
    P.append(torus('wheel', 0.12, 0.018, red, 24, 6, at=(0, 0, 0.27), rx=PI / 2))
    for k in range(3):
        P.append(box('spoke', -0.12, -0.008, -0.008, 0.12, 0.008, 0.008, red, at=(0, 0, 0.27), rz=k * PI / 3))
    return finish(join('pipeValve', P), 320, 40)


def panel():
    body = M('panel', 0x24303A, Lay.METAL, 0.4, 0.0, 0.8)
    screw = M('panelscrew', 0x8A9AA4, Lay.METAL, 0.3, 0.0, 1.0)
    P = [box('panel', -0.35, -0.25, 0.0, 0.35, 0.25, 0.06, body, bev=0.012, seg=2)]
    for sx in (-1, 1):
        for sy in (-1, 1):
            P.append(cyl('screw', 0.012, 0.012, 0.06, 0.066, screw, 6, 'z', at=(sx * 0.31, sy * 0.21, 0)))
    P.append(box('frame', -0.3, -0.2, 0.058, 0.3, 0.2, 0.062, M('panelglass', 0x0E161C, Lay.SMOOTH, 0.1)))
    return finish(join('panel', P), 300, 35)


def panel_bars():
    m = M('panelbar', WHITE, Lay.SMOOTH, 0.3, 0.7, 0.0, Mode.UNLIT)
    P = [box('bar', -0.27, -0.16 + k * 0.12, 0.062, -0.27 + 0.22 + 0.13 * k, -0.12 + k * 0.12, 0.068, m) for k in range(3)]
    return finish(join('panelBars', P), 100, 50)


def ivy(seed=7):
    m = M('ivy', 0x3E6A34, Lay.SMOOTH, 0.8, 0.0, 0.0, Mode.SWAY, uv='sway', uvs=2.0, sway=(0.5, -0.8))
    lf = M('ivyleaf', 0x4E8A40, Lay.SMOOTH, 0.7, 0.0, 0.0, Mode.SWAY, uv='sway', uvs=2.0, sway=(0.5, -0.8))
    R = rng(seed)
    P = []
    for k in range(5):
        vx = (k - 2) * 0.16; ln = 0.6 + R.uniform(0, 0.7)
        pts = [(vx + math.sin(i * 1.1 + k) * 0.03, 0.5 - ln * i / 6, 0.03 + 0.02 * math.sin(i)) for i in range(7)]
        P.append(curve_tube('vine', pts, 0.014, m, 5, radii=[0.016 - 0.008 * i / 6 for i in range(7)]))
        for i in range(1, 7):
            x, y, z = pts[i]
            s = 1 if (i + k) % 2 == 0 else -1
            bm = bmesh.new()
            vs = [bm.verts.new(G(x, y, z + 0.01)), bm.verts.new(G(x + s * 0.05, y + 0.02, z + 0.04)), bm.verts.new(G(x + s * 0.09, y - 0.03, z + 0.03)),
                  bm.verts.new(G(x + s * 0.04, y - 0.06, z + 0.03))]
            bm.faces.new(vs)
            lo = k3m.from_bm('leaf', bm, lf)
            k3m.solidify(lo, 0.003)
            P.append(place(lo))
    return finish(join('ivy', P), 320)


# ================================================================== tops of the mountain, the valley
def tree(pink):
    bark = M('bark', 0x5A3E2E, Lay.WOOD, 0.9)
    leaf = M('blossom', 0xF08AC8, Lay.SKIN, 0.85) if pink else M('canopy', 0x5E9E50, Lay.MOSS, 0.85)
    R = rng(21 if pink else 23)
    # a trunk that leans a little, with three boughs
    trunk = [(0.0, 0.0, 0.0), (0.03, 0.5, 0.0), (0.0, 1.0, 0.04), (-0.04, 1.4, 0.0)]
    P = [curve_tube('trunk', trunk, 0.12, bark, 10, radii=[0.14, 0.11, 0.09, 0.07])]
    roots = []
    for k in range(4):
        a = k * PI / 2 + 0.4
        P.append(curve_tube('root', [(math.cos(a) * 0.05, 0.12, math.sin(a) * 0.05), (math.cos(a) * 0.18, 0.02, math.sin(a) * 0.18), (math.cos(a) * 0.26, -0.03, math.sin(a) * 0.26)],
                            0.04, bark, 6, radii=[0.05, 0.03, 0.012]))
    tips = []
    for k in range(3):
        a = k * 2 * PI / 3 + 0.3
        tip = (math.cos(a) * 0.45, 1.55 + 0.1 * k, math.sin(a) * 0.45)
        P.append(curve_tube('bough', [(0.0, 1.05 + k * 0.12, 0.02), (tip[0] * 0.5, tip[1] - 0.1, tip[2] * 0.5), tip], 0.05, bark, 6, radii=[0.06, 0.04, 0.02]))
        tips.append(tip)
    # the crown: soft clumps over the boughs, melted together
    el = [(0.0, 1.62, 0.0, 0.55, (1.0, 0.8, 1.0))]
    for (x, y, z) in tips:
        el.append((x, y + 0.08, z, 0.38, (1.0, 0.85, 1.0)))
    for k in range(5):
        a = R.uniform(0, 2 * PI)
        el.append((math.cos(a) * 0.35, 1.75 + R.uniform(-0.15, 0.25), math.sin(a) * 0.35, R.uniform(0.25, 0.36)))
    crown = blob('crown', el, leaf, res=0.04)
    deform(crown, lambda P_, N: P_ + N * ((fbm3(P_, 5.0, 3) - 0.5) * 0.12)[:, None])
    P.append(crown)
    return finish(join('tree', P), 1000)


def tree_far(pink):
    """The same tree for the valley, seen from far away: a few hundred triangles."""
    return finish(tree(pink), 260)


def boulder(seed):
    m = M('boulder', WHITE, Lay.ROCK, 0.95)
    b = rock_blob(0.45, seed, m, 3, 0.72, 0.45)
    return finish(b, 500)


def mast():
    m = M('mastm', 0x8A9AA4, Lay.METAL, 0.35, 0.0, 0.9)
    red = M('beacon', 0xFF4040, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    P = [cyl('mast', 0.05, 0.035, 0.0, 2.2, m, 8, 'y'), cyl('foot', 0.14, 0.12, 0.0, 0.08, m, 10, 'y', bev=0.01, bseg=1)]
    for k in range(4):
        y = 0.4 + k * 0.45
        for q in range(3):
            P.append(box('rung', -0.012, -0.012, 0.0, 0.012, 0.012, 0.18, m, at=(0, y, 0), ry=q * 2 * PI / 3, rx=-0.6))
    P.append(cyl('dish', 0.0, 0.12, 0.04, 0.1, m, 12, 'x', at=(0, 1.8, 0)))
    P.append(sph('beacon', 0.04, red, (0, 2.22, 0), seg=10, rings=6))
    return finish(join('mast', P), 600, 40)


def spire():
    """A crystal spire of the cave valley: unit height, scaled per instance."""
    m = M('spire', WHITE, Lay.ICE, 0.15, 0.45, 0.0, Mode.CORE)
    P = [lathe('spire', [(0.0, 0.0), (1.0, 0.0), (1.05, 0.78), (0.0, 1.0)], m, 6)]
    for k in range(2):
        a = k * PI + 0.5
        c = lathe('side', [(0.0, 0.0), (0.45, 0.0), (0.5, 0.3), (0.0, 0.42)], m, 6)
        P.append(place(c, (math.cos(a) * 0.8, 0.0, math.sin(a) * 0.8), rx=math.sin(a) * 0.4, rz=-math.cos(a) * 0.4))
    return finish(join('spire', P), 200, 8)


def island():
    """An island floating over the void: unit radius, unit depth (scaled per instance)."""
    m = M('island', WHITE, Lay.BASALT, 0.9)
    # flat on top (crystals stand on it whatever the island's height), rugged underneath
    ob = lathe('island', [(0.0, -1.0), (0.18, -0.85), (0.35, -0.6), (0.62, -0.38), (0.85, -0.18), (1.0, -0.02), (0.92, 0.012), (0.5, 0.025), (0.0, 0.03)], m, 20)
    deform(ob, lambda P, N: P + N * ((fbm3(P, 2.2, 9, 4) - 0.5) * 0.25 * np.clip(-P[:, 2] / 0.12, 0.0, 1.0))[:, None])
    return finish(ob, 700)


# ================================================================== lights
def brazier():
    iron = M('brazier', 0x2A2420, Lay.METAL, 0.6, 0.0, 0.8)
    fire = M('fire', 0xFF7A20, Lay.SMOOTH, 0.5, 1.0, 0.0, Mode.UNLIT)
    coal = M('coal', 0xFF3A10, Lay.SMOOTH, 0.6, 0.8, 0.0, Mode.UNLIT)
    P = []
    for k in range(3):
        a = k * 2 * PI / 3
        P.append(curve_tube('leg', [(math.cos(a) * 0.16, 0.0, math.sin(a) * 0.16), (math.cos(a) * 0.08, 0.2, math.sin(a) * 0.08), (math.cos(a) * 0.1, 0.36, math.sin(a) * 0.1)],
                            0.02, iron, 6))
    P.append(torus('ring', 0.1, 0.015, iron, 16, 5, at=(0, 0.2, 0)))
    P.append(lathe('bowl', [(0.05, 0.35), (0.16, 0.38), (0.24, 0.45), (0.26, 0.53), (0.24, 0.53), (0.21, 0.47), (0.12, 0.42), (0.0, 0.41)], iron, 20))
    P.append(lathe('coals', [(0.0, 0.47), (0.2, 0.47), (0.17, 0.5), (0.0, 0.51)], coal, 14))
    fl = blob('flame', [(0.0, 0.58, 0.0, 0.12, (1.0, 1.3, 1.0)), (0.05, 0.66, 0.02, 0.07), (-0.05, 0.64, -0.03, 0.06), (0.0, 0.74, 0.0, 0.045)], fire, res=0.025)
    P.append(fl)
    return finish(join('brazier', P), 600, 40)


def panel_light():
    body = M('lamphouse', 0x2E3A40, Lay.METAL, 0.4, 0.0, 0.8)
    light = M('lamplight', 0xD8FCFF, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    P = [box('house', -0.4, -0.12, -0.02, 0.4, 0.12, 0.06, body, bev=0.015, seg=2),
         box('light', -0.34, -0.06, 0.058, 0.34, 0.06, 0.08, light, bev=0.008, seg=1)]
    for x in (-0.37, 0.37):
        P.append(box('cap', x - 0.03, -0.13, 0.0, x + 0.03, 0.13, 0.085, body, bev=0.01, seg=1))
    return finish(join('panelLight', P), 300, 35)


def lantern_flower():
    bulb = M('bulb', 0xFFB0E8, Lay.SMOOTH, 0.5, 0.9, 0.0, Mode.CORE)
    sep = M('sepal', 0x3E6A3A, Lay.SMOOTH, 0.7)
    P = [sph('bulb', 0.13, bulb, (0, 0, 0), s=(1, 1.1, 1), seg=20, rings=12)]
    for k in range(5):
        a = k * 2 * PI / 5
        bm = bmesh.new()
        vs = [bm.verts.new(G(0, 0.15, 0)), bm.verts.new(G(math.cos(a - 0.3) * 0.08, 0.1, math.sin(a - 0.3) * 0.08)),
              bm.verts.new(G(math.cos(a) * 0.14, 0.02, math.sin(a) * 0.14)), bm.verts.new(G(math.cos(a + 0.3) * 0.08, 0.1, math.sin(a + 0.3) * 0.08))]
        bm.faces.new(vs)
        o = k3m.from_bm('sepal', bm, sep)
        k3m.solidify(o, 0.006)
        P.append(place(o))
    P.append(cyl('stalk', 0.012, 0.012, 0.13, 0.2, sep, 6, 'y'))
    return finish(join('lanternFlower', P), 300)


def rune_stone():
    m = M('runestone', 0x2A2236, Lay.BASALT, 0.8)
    st = k3m.cube('stone', GS(0.44, 0.6, 0.16), m)
    k3m.bevel(st, 0.04, 2, 40)
    k3m.remesh(st, 0.025)
    place(st, (0, 0, 0.05))
    worn(st, 0.03, 9.0, 4)
    groove = M('rgroove', 0x120E18, Lay.SMOOTH, 0.7)
    P = [st, box('g1', -0.04, -0.22, 0.124, 0.04, 0.22, 0.132, groove), box('g2', -0.15, -0.04, 0.124, 0.15, 0.04, 0.132, groove)]
    return finish(join('runeStone', P), 400, 40)


def rune_cross():
    m = M('runeglow', WHITE, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    P = [box('r1', -0.03, -0.2, 0.132, 0.03, 0.2, 0.14, m), box('r2', -0.13, -0.03, 0.132, 0.13, 0.03, 0.14, m)]
    return finish(join('runeCross', P), 60, 50)


# ================================================================== the open edge
def post0():
    m = M('post0', WHITE, Lay.ROCK, 0.9)
    st = k3m.cube('post', GS(0.2, 0.56, 0.2), m)
    k3m.bevel(st, 0.03, 2, 40)
    k3m.remesh(st, 0.02)
    place(st, (0, 0.28, 0))
    worn(st, 0.02, 12.0, 2)
    cap = k3m.cube('cap', GS(0.26, 0.06, 0.26), m)
    k3m.bevel(cap, 0.02, 2, 40)
    place(cap, (0, 0.6, 0))
    return finish(join('post.0', [st, cap]), 280, 40)


def post_crystal():
    m = M('postcr', WHITE, Lay.ICE, 0.15, 0.5, 0.0, Mode.CORE)
    return finish(crystal(0.3, 0.07, m, 6), 40, 8)


def post1():
    iron = M('post1', 0x2E2A28, Lay.METAL, 0.5, 0.0, 0.85)
    P = [cyl('shaft', 0.045, 0.04, 0.0, 0.72, iron, 8, 'y'), cyl('collar', 0.07, 0.07, 0.0, 0.06, iron, 8, 'y', bev=0.01, bseg=1),
         torus('ring', 0.05, 0.012, iron, 12, 4, at=(0, 0.66, 0))]
    P.append(lathe('spear', [(0.0, 0.72), (0.06, 0.74), (0.045, 0.8), (0.0, 0.88)], iron, 8))
    return finish(join('post.1', P), 300, 35)


def post2():
    m = M('post2', 0x9AB0BA, Lay.METAL, 0.3, 0.0, 1.0)
    P = [cyl('shaft', 0.03, 0.03, 0.0, 0.7, m, 10, 'y'), cyl('foot', 0.06, 0.05, 0.0, 0.05, m, 10, 'y', bev=0.008, bseg=1),
         sph('knob', 0.04, m, (0, 0.71, 0), seg=10, rings=6)]
    return finish(join('post.2', P), 250, 40)


def post3():
    wood = M('post3', 0x6A4A32, Lay.WOOD, 0.85)
    rope = M('rope', 0xB89A6A, Lay.WOOD, 0.9)
    prof = [(0.0, 0.0)] + [(0.06 - 0.005 * t + 0.004 * math.sin(t * 17), 0.68 * t) for t in np.linspace(0, 1, 8)] + [(0.04, 0.7), (0.0, 0.71)]
    P = [lathe('post', prof, wood, 10)]
    P.append(torus('rope', 0.062, 0.013, rope, 14, 5, at=(0, 0.56, 0)))
    P.append(torus('rope', 0.062, 0.013, rope, 14, 5, at=(0, 0.6, 0)))
    return finish(join('post.3', P), 260)


def flower():
    m = M('flower', WHITE, Lay.SKIN, 0.5, 0.25)
    c = M('flowerheart', 0xFFE070, Lay.SMOOTH, 0.4, 0.3)
    stem = M('flowerstem', 0x4E8A40, Lay.SMOOTH, 0.7)
    P = [cyl('stem', 0.006, 0.006, 0.0, 0.07, stem, 5, 'y'), sph('heart', 0.018, c, (0, 0.075, 0), seg=8, rings=5)]
    for k in range(5):
        a = k * 2 * PI / 5
        P.append(sph('petal', 0.03, m, (math.cos(a) * 0.035, 0.072, math.sin(a) * 0.035), s=(1.0, 0.35, 0.6), seg=8, rings=5))
        place(P[-1], ry=0.0)
    return finish(join('flower', P), 300)


def post4():
    m = M('post4', 0x2A2236, Lay.BASALT, 0.6)
    st = lathe('obelisk', [(0.0, 0.0), (0.17, 0.0), (0.17, 0.05), (0.135, 0.08), (0.125, 0.6), (0.0, 0.72)], m, 4)
    return finish(place(st, ry=PI / 4), 100, 30)


def rune():
    m = M('runestrip', WHITE, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    return finish(box('rune', -0.025, 0.2, -0.097, 0.025, 0.52, -0.087, m), 20, 50)


def lantern0():
    m = M('lant0', WHITE, Lay.ICE, 0.12, 0.6, 0.0, Mode.CORE)
    P = [lathe('gem', [(0.0, -0.05), (0.05, 0.0), (0.06, 0.2), (0.0, 0.34)], m, 6)]
    return finish(join('lantern.0', P), 60, 8)


def lantern1():
    iron = M('lant1', 0x2E2A28, Lay.METAL, 0.5, 0.0, 0.85)
    ember = M('ember', 0xFF7A20, Lay.SMOOTH, 0.5, 1.0, 0.0, Mode.UNLIT)
    P = [sph('ember', 0.085, ember, (0, -0.02, 0), seg=12, rings=8)]
    for k in range(4):
        P.append(box('bar', -0.006, -0.12, -0.006, 0.006, 0.08, 0.006, iron, at=(math.cos(k * PI / 2 + PI / 4) * 0.1, 0, math.sin(k * PI / 2 + PI / 4) * 0.1)))
    P.append(lathe('roof', [(0.0, 0.08), (0.13, 0.08), (0.0, 0.17)], iron, 4, ry=PI / 4))
    P.append(cyl('base', 0.12, 0.12, -0.14, -0.11, iron, 4, 'y'))
    return finish(join('lantern.1', P), 300, 35)


def lantern2():
    glass = M('lant2', 0xD8FCFF, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    frame = M('lant2f', 0x9AB0BA, Lay.METAL, 0.3, 0.0, 1.0)
    P = [box('glow', -0.055, -0.055, -0.055, 0.055, 0.055, 0.055, glass, bev=0.01, seg=1)]
    for y in (-0.065, 0.065):
        P.append(box('rim', -0.068, y - 0.01, -0.068, 0.068, y + 0.01, 0.068, frame, bev=0.004, seg=1))
    return finish(join('lantern.2', P), 200, 35)


def lantern3():
    bulb = M('lant3', 0xFFB0E8, Lay.SMOOTH, 0.5, 0.9, 0.0, Mode.CORE)
    leaf = M('lant3l', 0x3E6A3A, Lay.SMOOTH, 0.7)
    P = [sph('bulb', 0.11, bulb, s=(1, 1.15, 1), seg=16, rings=10), lathe('cup', [(0.0, 0.08), (0.07, 0.1), (0.04, 0.14), (0.0, 0.15)], leaf, 10)]
    return finish(join('lantern.3', P), 400)


def lantern4():
    m = M('lant4', WHITE, Lay.SMOOTH, 0.3, 1.0, 0.0, Mode.UNLIT)
    return finish(sph('orb', 0.07, m, seg=14, rings=8), 200)


# ================================================================== fittings of machines
def bearing():
    m = M('bearing', 0x3C3E44, Lay.METAL, 0.45, 0.0, 0.9)
    dark = M('bearingd', 0x26282E, Lay.METAL, 0.4, 0.0, 1.0)
    P = [box('block', -0.15, -0.15, -0.1, 0.15, 0.15, 0.1, m, bev=0.03, seg=2), cyl('hub', 0.07, 0.07, -0.12, 0.12, dark, 14, 'z', bev=0.01, bseg=1)]
    for sx in (-1, 1):
        for sy in (-1, 1):
            P.append(cyl('bolt', 0.016, 0.016, 0.1, 0.112, dark, 6, 'z', at=(sx * 0.1, sy * 0.1, 0)))
            P.append(cyl('bolt', 0.016, 0.016, -0.112, -0.1, dark, 6, 'z', at=(sx * 0.1, sy * 0.1, 0)))
    return finish(join('bearing', P), 280, 35)


def hanger():
    m = M('hanger', 0x34363C, Lay.METAL, 0.4, 0.0, 0.9)
    P = [box('plate', -0.22, 0.0, -0.1, 0.22, 0.55, 0.1, m, bev=0.025, seg=2)]
    for x in (-0.14, 0.14):
        P.append(cyl('bolt', 0.02, 0.02, 0.1, 0.115, M('hbolt', 0x8A8E98, Lay.METAL, 0.3, 0.0, 1.0), 6, 'z', at=(x, 0.42, 0)))
    return finish(join('hanger', P), 300, 35)


def hub_drum():
    m = M('drum', 0x3A3C42, Lay.METAL, 0.35, 0.0, 0.95)
    dark = M('drumd', 0x24262C, Lay.METAL, 0.4, 0.0, 1.0)
    P = [cyl('drum', 0.3, 0.3, -0.12, 0.12, m, 24, 'z', bev=0.025)]
    for z in (-0.125, 0.125):
        P.append(torus('rim', 0.22, 0.012, dark, 24, 5, at=(0, 0, z), rx=PI / 2))
        for k in range(6):
            a = k * PI / 3
            P.append(cyl('bolt', 0.02, 0.02, z - 0.006, z + 0.006, dark, 6, 'z', at=(math.cos(a) * 0.16, math.sin(a) * 0.16, 0)))
    return finish(join('hubDrum', P), 520, 35)


def launcher():
    body = M('launcher', 0x4E4A40, Lay.METAL, 0.4, 0.0, 0.8)
    hatch = M('hatch', 0x1C1C20, Lay.METAL, 0.5, 0.0, 0.6)
    yel = M('lstripe', 0xE0A020, Lay.SMOOTH, 0.5)
    P = [box('block', -0.45, -0.45, -ZW, 0.45, 0.45, ZW, body, bev=0.06, seg=3)]
    for z in ROW5:
        P.append(cyl('hatch', 0.17, 0.17, 0.44, 0.455, hatch, 16, 'y', at=(0, 0, z)))
        P.append(torus('hrim', 0.18, 0.012, body, 20, 5, at=(0, 0.455, z)))
    for k in range(3):
        for s in (-1, 1):
            P.append(box('stripe', -0.35 + k * 0.28, -0.4, s * ZW - 0.01, -0.21 + k * 0.28, 0.4, s * ZW + 0.01, yel))
    for z in (-2.4, -0.8, 0.8, 2.4):
        P.append(box('rib', -0.47, -0.47, z - 0.04, 0.47, 0.47, z + 0.04, body, bev=0.012, seg=1))
    return finish(join('launcher', P), 1200, 32)


def emitter_box():
    body = M('ebox', 0x3A3E46, Lay.METAL, 0.35, 0.0, 0.9)
    dark = M('eboxd', 0x22242A, Lay.METAL, 0.35, 0.0, 0.9)
    P = [box('house', -0.42, -0.3, -ZW, 0.18, 0.3, ZW, body, bev=0.05, seg=3), box('nose', 0.17, -0.15, -ZW + 0.06, 0.37, 0.15, ZW - 0.06, dark, bev=0.03, seg=2)]
    for k in range(-5, 6):
        P.append(box('fin', 0.17, -0.19, k * 0.7 - 0.035, 0.385, 0.19, k * 0.7 + 0.035, dark, bev=0.01, seg=1))
    return finish(join('emitterBox', P), 600, 32)


def emitter_lens():
    m = M('elens', WHITE, Lay.SMOOTH, 0.3, 0.8, 0.0, Mode.UNLIT)
    return finish(box('lens', 0.37, -0.055, -ZW + 0.1, 0.385, 0.055, ZW - 0.1, m, bev=0.004, seg=1), 60, 50)


def receiver():
    m = M('receiver', 0x3A3E46, Lay.METAL, 0.4, 0.0, 0.9)
    dark = M('recvd', 0x1A1C20, Lay.SMOOTH, 0.2)
    P = [box('block', -0.32, -0.32, -ZW, 0.32, 0.32, ZW, m, bev=0.05, seg=3)]
    for z in ROW5:
        for s in (-1, 1):
            P.append(cyl('eye', 0.1, 0.1, s * 0.32 - 0.01, s * 0.32 + 0.01, dark, 16, 'x', at=(0, 0, z)))
    return finish(join('receiver', P), 560, 32)


def fan_housing():
    m = M('fanhouse', 0x40444C, Lay.METAL, 0.4, 0.0, 0.9)
    ring = M('fanring', 0x22242A, Lay.METAL, 0.4, 0.0, 0.9)
    yel = M('fstripe', 0xE0B020, Lay.SMOOTH, 0.5)
    P = [box('base', -0.5, 0.0, -ZW, 0.5, 0.16, ZW, m, bev=0.03, seg=2)]
    for z in ROW3:
        P.append(torus('ring', 0.46, 0.045, ring, 32, 8, at=(0, 0.2, z)))
        for k in range(4):
            P.append(box('post', -0.03, 0.12, -0.03, 0.03, 0.2, 0.03, ring, at=(math.cos(k * PI / 2 + PI / 4) * 0.46, 0, z + math.sin(k * PI / 2 + PI / 4) * 0.46)))
    for s in (-1, 1):
        P.append(box('edge', s * 0.5 - 0.01, 0.02, -ZW + 0.05, s * 0.5 + 0.01, 0.14, ZW - 0.05, yel))
    return finish(join('fanHousing', P), 1200, 35)


def sentry_bearing():
    m = M('sbear', 0x3A3E46, Lay.METAL, 0.4, 0.0, 0.9)
    yel = M('sstripe', 0xE0B020, Lay.SMOOTH, 0.5)
    blk = M('sblack', 0x202226, Lay.SMOOTH, 0.5)
    P = [box('block', -0.3, -0.3, -0.12, 0.3, 0.3, 0.12, m, bev=0.04, seg=2)]
    for k in range(6):
        P.append(box('st', -0.31 + k * 0.105, -0.31, 0.12, -0.31 + (k + 1) * 0.105, 0.31, 0.135, yel if k % 2 == 0 else blk))
    P.append(cyl('hub', 0.1, 0.1, -0.14, 0.14, m, 16, 'z', bev=0.01, bseg=1))
    return finish(join('sentryBearing', P), 500, 35)


def exit_arch():
    m = M('arch', WHITE, Lay.ROCK, 0.8)
    w = 0.8 + 0.22
    P = []
    for s in (-1, 1):
        for k in range(4):
            st = k3m.cube('stone', GS(0.4, 0.44, 0.28), m)
            k3m.bevel(st, 0.04, 2, 40)
            place(st, (0, 0.24 + k * 0.475, s * w), ry=(k % 2 - 0.5) * 0.06)
            P.append(st)
    for k in range(9):
        a = PI * k / 8
        st = k3m.cube('voussoir', GS(0.44, 0.2, 0.3), m)
        k3m.bevel(st, 0.03, 2, 40)
        place(st, (0, 1.9 + math.sin(a) * 0.55, math.cos(a) * w), rx=-a + PI / 2)
        P.append(st)
    key = k3m.cube('key', GS(0.48, 0.26, 0.2), m)
    k3m.bevel(key, 0.03, 2, 40)
    place(key, (0, 2.48, 0))
    P.append(key)
    for p in P:
        worn(p, 0.02, 10.0, 6)
    return finish(join('exitArch', P), 2500, 35)


def exit_sill():
    w = 0.8 + 0.22
    return finish(box('sill', -0.45, 0.0, -w - 0.2, 0.45, 0.06, w + 0.2, M('sill', 0x2A2C34, Lay.METAL, 0.5, 0.0, 0.6), bev=0.012, seg=1), 100, 35)


def exit_glow():
    m = M('exitglow', WHITE, Lay.SMOOTH, 0.3, 0.9, 0.0, Mode.UNLIT)
    w = 0.8 + 0.22
    P = []
    for s in (-1, 1):
        for side in (-1, 1):
            for k in range(3):
                x0 = side * 0.2
                P.append(box('rune', min(x0, x0 + side * 0.006), 0.4 + k * 0.45, s * w - 0.05, max(x0, x0 + side * 0.006), 0.6 + k * 0.45, s * w + 0.05, m))
    P.append(box('line', -0.3, 0.06, -w + 0.05, 0.3, 0.066, w - 0.05, m))
    return finish(join('exitGlow', P), 200, 50)


def checkpoint_mast():
    m = M('cpmast', 0x8A8E98, Lay.METAL, 0.3, 0.0, 1.0)
    base = M('cpbase', 0x4A4E58, Lay.METAL, 0.35, 0.0, 1.0)
    gold = M('cpball', 0xFFD860, Lay.SMOOTH, 0.3, 0.2, 1.0)
    P = [cyl('pole', 0.05, 0.04, 0.0, 2.5, m, 10, 'y'), lathe('base', [(0.0, 0.0), (0.19, 0.0), (0.18, 0.06), (0.14, 0.1), (0.06, 0.12), (0.0, 0.12)], base, 16)]
    for y in (0.6, 1.4, 2.1):
        P.append(torus('ring', 0.05, 0.01, base, 12, 4, at=(0, y, 0)))
    P.append(sph('ball', 0.08, gold, (0, 2.52, 0), seg=14, rings=8))
    return finish(join('mastCheckpoint', P), 380, 40)


# ================================================================== the build
BUILD = [
    ('crystals.0', lambda: crystals(1)), ('crystals.1', lambda: crystals(2)), ('crystals.2', lambda: crystals(3)),
    ('bigCrystals', lambda: crystals(4, True)),
    ('mushStems', mush_stems), ('mushCaps', mush_caps), ('grass', grass), ('pebbles.0', lambda: pebbles(1)), ('pebbles.1', lambda: pebbles(2)),
    ('scrap', scrap), ('barrel', barrel), ('canister', canister), ('canisterBand', canister_band),
    ('stalactite.0', lambda: stalactite(1)), ('stalactite.1', lambda: stalactite(2)), ('stalCrystal', stal_crystal),
    ('vine', vine), ('chain', chain), ('cable', cable),
    ('wallCrystals', wall_crystals), ('pipeValve', pipe_valve), ('panel', panel), ('panelBars', panel_bars), ('ivy', ivy),
    ('tree.0', lambda: tree(True)), ('tree.1', lambda: tree(False)), ('treeFar.0', lambda: tree_far(True)), ('treeFar.1', lambda: tree_far(False)), ('boulder.0', lambda: boulder(1)), ('boulder.1', lambda: boulder(2)),
    ('mast', mast), ('spire', spire), ('island', island),
    ('brazier', brazier), ('panelLight', panel_light), ('lanternFlower', lantern_flower), ('runeStone', rune_stone), ('runeCross', rune_cross),
    ('post.0', post0), ('postCrystal', post_crystal), ('post.1', post1), ('post.2', post2), ('post.3', post3), ('flower', flower),
    ('post.4', post4), ('rune', rune),
    ('lantern.0', lantern0), ('lantern.1', lantern1), ('lantern.2', lantern2), ('lantern.3', lantern3), ('lantern.4', lantern4),
    ('bearing', bearing), ('hanger', hanger), ('hubDrum', hub_drum), ('launcher', launcher), ('emitterBox', emitter_box), ('emitterLens', emitter_lens),
    ('receiver', receiver), ('fanHousing', fan_housing), ('sentryBearing', sentry_bearing), ('exitArch', exit_arch), ('exitSill', exit_sill), ('exitGlow', exit_glow),
    ('mastCheckpoint', checkpoint_mast),
]
# what each piece stands against while its occlusion is baked: the floor, a ceiling over it, the back cliff behind it
WALL = {'wallCrystals', 'pipeValve', 'panel', 'panelBars', 'ivy', 'panelLight', 'runeStone', 'runeCross'}
CEIL = {'stalactite.0', 'stalactite.1', 'stalCrystal', 'vine', 'chain', 'cable'}
FREE = {'spire', 'island', 'lantern.0', 'lantern.1', 'lantern.2', 'lantern.3', 'lantern.4', 'emitterLens', 'canisterBand', 'exitGlow', 'rune', 'postCrystal', 'flower',
        'launcher', 'emitterBox', 'receiver', 'bearing', 'hubDrum', 'hanger', 'sentryBearing', 'lanternFlower', 'exitSill'}


def backdrop(name):
    """A plane the piece stands against while its ambient occlusion is baked (not exported)."""
    if name in FREE:
        return None
    m = M('backdrop', 0x808080, Lay.ROCK, 0.9)
    if name in WALL:
        return box('bd', -3, -3, -0.2, 3, 3, -0.01, m)
    if name in CEIL:
        return box('bd', -3, 0.0, -3, 3, 0.2, 3, m)
    return box('bd', -6, -0.2, -6, 6, -0.002, 6, m)


def preview(ob, path):
    from objects import preview as opreview
    opreview(ob, path)


def main(argv):
    out = 'core/src/main/resources/models/kit.k3m'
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
        bd = backdrop(name)
        k3m.bake_ao([ob], samples=48, dist=0.25)
        if bd is not None:
            k3m.remove(bd)
        a = k3m.arrays(ob)
        meshes.append((name, a, (0.0, 0.0, 0.0)))
        print('%-14s %s' % (name, k3m.stats(meshes[-1:])), flush=True)
        if pdir:
            os.makedirs(pdir, exist_ok=True)
            preview(ob, os.path.join(pdir, 'kit_%s.png' % name))
    os.makedirs(os.path.dirname(out) or '.', exist_ok=True)
    k3m.write(out, meshes)
    print('wrote', out, k3m.stats(meshes))


if __name__ == '__main__':
    args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else sys.argv[1:]
    main(args)
