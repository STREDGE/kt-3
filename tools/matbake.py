"""
The material textures of the 3D mode, modelled and baked in Blender.

For each material a patch of real relief is built: stones with rounded, chipped edges and
cracks between them, bricks set in mortar, planks with grain, knots and nails, metal panels
with grooves and rivets, basalt columns, moss tufts, a grate of round bars... as a dense mesh
one tile wide whose shape repeats seamlessly (every pattern is periodic over the tile, and the
mesh runs a little past the tile on every side). Cycles then bakes it onto a flat plane:
tangent-space normals, and in an emission pass albedo, roughness and ray-traced ambient
occlusion. Each layer becomes two JPEGs in core/src/main/resources/mat:
  <name>_n.jpg  normal x, normal y, height
  <name>_c.jpg  albedo, roughness, cavity (ambient occlusion)
Albedo, roughness and cavity are scaled to the means of the textures the game made before
(stats.json from `TEXSTATS=<file> gradlew :core:test --tests kt3.TexDumpTest`), the relief to
their bump (a little stronger): the look and the baked level light stay calibrated.

Usage: /opt/bpyenv/bin/python tools/matbake.py <stats.json> <out dir> [name,name,...]
"""
import json
import math
import os
import sys
import time

import numpy as np
import bpy

N_OUT = 512          # texture size in the game
SS = 2               # baked at SS times that, then filtered down
GRID = N_OUT * SS    # mesh cells across the tile
BORDER = 64          # mesh cells past the tile on every side (ambient occlusion sees across the seam)


# ---------------------------------------------------------------- periodic noise over the unit tile
def hsh(ix, iy, s):
    ix = np.asarray(ix, np.int64); iy = np.asarray(iy, np.int64)
    h = (ix * 374761393 + iy * 668265263 + s * 1442695041) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    h = h ^ (h >> 16)
    return (h & 0xFFFFFF).astype(np.float64) / 16777215.0


def ss(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def perlin(x, y, px, py, s):
    """Gradient noise in about -1..1, period px along x and py along y (lattice units)."""
    xf = np.floor(x); yf = np.floor(y)
    fx = x - xf; fy = y - yf
    xi = xf.astype(np.int64); yi = yf.astype(np.int64)

    def g(i, j, dx, dy):
        a = hsh(np.mod(i, px), np.mod(j, py), s) * 6.283185307179586
        return np.cos(a) * dx + np.sin(a) * dy

    u = fx * fx * fx * (fx * (fx * 6 - 15) + 10)
    v = fy * fy * fy * (fy * (fy * 6 - 15) + 10)
    a = g(xi, yi, fx, fy); b = g(xi + 1, yi, fx - 1, fy)
    c = g(xi, yi + 1, fx, fy - 1); d = g(xi + 1, yi + 1, fx - 1, fy - 1)
    return 1.41 * (a + (b - a) * u + (c - a + (d - c - b + a) * u) * v)


def fbm(X, Y, f, octaves, s, gain=0.5, ax=1, ay=1):
    tot = 0.0; amp = 1.0; norm = 0.0
    for o in range(octaves):
        fx = f * ax * 2 ** o; fy = f * ay * 2 ** o
        tot = tot + perlin(X * fx, Y * fy, fx, fy, s + o * 31) * amp
        norm += amp; amp *= gain
    return tot / norm


def ridge(X, Y, f, octaves, s, gain=0.5):
    """Sharp crests (1 on the crest), 0..1."""
    tot = 0.0; amp = 1.0; norm = 0.0
    for o in range(octaves):
        fr = f * 2 ** o
        r = 1.0 - np.abs(perlin(X * fr, Y * fr, fr, fr, s + o * 37))
        tot = tot + r * r * amp
        norm += amp; amp *= gain
    return tot / norm


def voronoi(X, Y, n, s, jit=0.9):
    """n x n cells over the tile. Returns the distance to the nearest point, the distance to the
    nearest cell edge (both in cell units), the cell's indices and the offset from its point."""
    x = X * n; y = Y * n
    xf = np.floor(x); yf = np.floor(y)
    fx = x - xf; fy = y - yf
    xi = xf.astype(np.int64); yi = yf.astype(np.int64)

    def pt(i, j):
        ci = np.mod(xi + i, n); cj = np.mod(yi + j, n)
        return (i + 0.5 + (hsh(ci, cj, s) - 0.5) * jit - fx, j + 0.5 + (hsh(ci, cj, s + 7) - 0.5) * jit - fy, ci, cj)

    best = np.full(x.shape, 1e9); mx = np.zeros(x.shape); my = np.zeros(x.shape)
    oi = np.zeros(x.shape, np.int64); oj = np.zeros(x.shape, np.int64)
    bci = np.zeros(x.shape, np.int64); bcj = np.zeros(x.shape, np.int64)
    for j in (-1, 0, 1):
        for i in (-1, 0, 1):
            px, py, ci, cj = pt(i, j)
            d = px * px + py * py
            m = d < best
            best[m] = d[m]; mx[m] = px[m]; my[m] = py[m]; oi[m] = i; oj[m] = j; bci[m] = ci[m]; bcj[m] = cj[m]
    edge = np.full(x.shape, 1e9)
    for j in range(-2, 3):
        for i in range(-2, 3):
            px, py, _, _ = pt(oi + i, oj + j)
            dx = px - mx; dy = py - my
            dd = dx * dx + dy * dy
            e = ((mx + px) * 0.5 * dx + (my + py) * 0.5 * dy) / np.sqrt(np.maximum(dd, 1e-12))
            edge = np.where(dd > 1e-8, np.minimum(edge, e), edge)
    return np.sqrt(best), edge, bci, bcj, -mx, -my


def rounded(e, r):
    """Profile of an edge rounded with radius r: 0 at the edge, 1 from r inwards (a quarter circle)."""
    t = np.clip(e / r, 0.0, 1.0)
    return np.sqrt(np.maximum(0.0, 1.0 - (1.0 - t) ** 2)) * (e > 0)


def wrap(d):
    return d - np.round(d)


# ---------------------------------------------------------------- the materials
# Each returns (height, albedo, roughness) over the tile coordinates X, Y; the height in free
# units (scaled later to the bump the material should have).

def m_rock(X, Y):
    wx = fbm(X, Y, 3, 3, 11) * 0.05; wy = fbm(X, Y, 3, 3, 12) * 0.05
    f1, e, ci, cj, ox, oy = voronoi(X + wx, Y + wy, 6, 3, 0.95)
    cid = hsh(ci, cj, 13); ang = hsh(ci, cj, 17) * 6.2832; tk = hsh(ci, cj, 19)
    rim = np.sqrt(ss(0.0, 0.3, e))
    tilt = (np.cos(ang) * ox + np.sin(ang) * oy) * (0.08 + 0.22 * tk)
    big = fbm(X, Y, 5, 4, 21)
    facets = ridge(X + wx, Y + wy, 10, 3, 23)
    grit = fbm(X, Y, 64, 2, 25)
    pf, _, pci, pcj, _, _ = voronoi(X, Y, 40, 27, 1.0)
    pr = hsh(pci, pcj, 28)
    pits = (1.0 - ss(0.0, 0.05 + 0.13 * pr, pf)) * (pr > 0.45) * ss(0.05, 0.3, fbm(X, Y, 4, 2, 31))
    chip = ss(0.15, 0.5, fbm(X, Y, 20, 2, 33)) * (1.0 - ss(0.04, 0.16, e))
    stone = 0.5 + 0.3 * (cid - 0.5) + tilt + big * 0.18 + facets * 0.16
    h = rim * stone - chip * 0.16 + grit * 0.025 - pits * 0.06 - (1.0 - ss(0.0, 0.07, e)) * 0.14
    alb = 0.6 + (cid - 0.5) * 0.24 + big * 0.14 + grit * 0.1 + facets * 0.07 - (1.0 - ss(0.0, 0.12, e)) * 0.26 - chip * 0.06
    alb = alb + ss(0.62, 0.82, fbm(X, Y, 96, 1, 29) * 0.5 + 0.5) * 0.12 - pits * 0.12
    rough = 0.9 + grit * 0.06 - rim * tk * 0.1
    return h, alb, rough


def m_strata(X, Y):
    warp = fbm(X, Y, 2, 3, 41) * 0.1 + fbm(X, Y, 8, 2, 43) * 0.015
    b = (Y + warp) * 9.0
    row = np.floor(b); fr = b - row
    ri = np.mod(row.astype(np.int64), 9)
    bid = hsh(ri, 0, 45); bk = hsh(ri, 1, 47)
    edge = np.minimum(fr, 1.0 - fr)
    body = np.sqrt(ss(0.0, 0.14 + 0.12 * bk, edge))
    streak = perlin(X * 16, (Y + warp) * 90, 16, 90, 49)
    jn = 2 + np.floor(bk * 3)
    ju = X * jn + hsh(ri, 2, 51)
    fj = ju - np.floor(ju)
    jd = np.minimum(fj, 1.0 - fj) / jn
    joint = (1.0 - ss(0.0, 0.006, jd + perlin(X * 32, Y * 32, 32, 32, 52) * 0.002)) * (bk > 0.35)
    grit = fbm(X, Y, 48, 3, 53)
    holes = (1.0 - ss(0.0, 0.22, voronoi(X, Y, 28, 55, 1.0)[0])) * ss(0.1, 0.35, fbm(X, Y, 5, 2, 57))
    h = body * (0.5 + 0.35 * (bid - 0.5) + streak * 0.07) + grit * 0.06 - holes * 0.08 - joint * 0.3
    alb = 0.62 + (bid - 0.5) * 0.34 + streak * 0.08 + grit * 0.08 - (1.0 - body) * 0.25 - holes * 0.12 - joint * 0.15
    rough = 0.88 + grit * 0.06
    return h, alb, rough


def m_cliff(X, Y):
    warp = fbm(X, Y, 2, 3, 141) * 0.2 + fbm(X, Y, 8, 2, 155) * 0.025
    bed = (Y + warp) * 7.0
    row = np.floor(bed); fr = bed - row
    rid = np.mod(row.astype(np.int64), 7)
    jn = 1 + np.floor(hsh(rid, 0, 143) * 2.99)
    ju = (X + fbm(X, Y, 4, 2, 157) * 0.1) * jn + hsh(rid, 1, 145)
    col = np.floor(ju); fj = ju - col
    cid = np.mod(col.astype(np.int64), jn.astype(np.int64))
    bid = hsh(cid, rid, 147)
    e = np.minimum(np.minimum(fr, 1.0 - fr) / 7.0, np.minimum(fj, 1.0 - fj) / jn * 0.9)
    edge = np.sqrt(ss(0.0, 0.022, e))
    tilt = (fj - 0.5) * (bid - 0.5) * 0.5 + (fr - 0.5) * (hsh(cid, rid, 153) - 0.5) * 0.5
    conch = ridge(X, Y, 10, 3, 159) * 0.2
    big = fbm(X, Y, 6, 3, 151)
    grit = fbm(X, Y, 48, 3, 149)
    crack = (1.0 - ss(0.0, 0.01 + 0.03 * (fbm(X, Y, 6, 2, 166) * 0.5 + 0.5), voronoi(X, Y, 7, 161, 1.0)[1])) * ss(-0.25, 0.15, fbm(X, Y, 3, 2, 167))
    chip = ss(0.2, 0.55, fbm(X, Y, 16, 2, 165)) * (1.0 - ss(0.004, 0.02, e))
    h = edge * (0.5 + bid * 0.25 + tilt + conch + big * 0.12) + grit * 0.05 - crack * 0.09 - chip * 0.12
    streak = perlin(X * 20, Y * 2, 20, 2, 163) * 0.5 + 0.5
    alb = 0.52 + (bid - 0.5) * 0.26 + big * 0.3 + grit * 0.15 - (1.0 - edge) * 0.3 - crack * 0.16 - np.maximum(streak - 0.62, 0.0) * 0.6
    rough = 0.86 + grit * 0.08
    return h, alb, rough


def m_basalt(X, Y):
    f1, e, ci, cj, ox, oy = voronoi(X, Y, 5, 91, 0.5)
    cid = hsh(ci, cj, 93)
    top = 0.35 + cid * 0.45
    bevel = np.sqrt(ss(0.0, 0.13, e))
    dish = -(ox * ox + oy * oy) * 0.25 * hsh(ci, cj, 95)
    frac = ridge(X, Y, 16, 3, 97) * 0.08
    grit = fbm(X, Y, 64, 2, 99)
    chip = ss(0.2, 0.55, fbm(X, Y, 24, 2, 101)) * (1.0 - ss(0.02, 0.1, e))
    h = bevel * (top + dish + frac) + grit * 0.02 - (1.0 - ss(0.0, 0.04, e)) * 0.25 - chip * 0.1
    alb = 0.5 + (cid - 0.5) * 0.22 + grit * 0.1 + (1.0 - bevel) * 0.1 - (1.0 - ss(0.0, 0.05, e)) * 0.3 - chip * 0.05
    rough = 0.78 + grit * 0.1 - frac * 0.5
    return h, alb, rough


def m_brick(X, Y):
    rows, cols = 12, 6
    bv = Y * rows; row = np.floor(bv); ri = np.mod(row.astype(np.int64), rows)
    off = np.where(ri % 2 == 0, 0.0, 0.5)
    bu = X * cols + off; col = np.floor(bu); cx = np.mod(col.astype(np.int64), cols)
    fu = bu - col; fv = bv - row
    bid = hsh(cx, ri, 131); b2 = hsh(cx, ri, 133); b3 = hsh(cx, ri, 135)
    mort = 0.0055 + 0.0025 * hsh(cx, ri, 137)
    wob = perlin(X * 48, Y * 48, 48, 48, 138) * 0.0015
    e = np.minimum(np.minimum(fu, 1.0 - fu) / cols, np.minimum(fv, 1.0 - fv) / rows) - mort + wob
    prof = rounded(e, 0.0065)
    chip = ss(0.2, 0.6, fbm(X, Y, 24, 2, 139)) * (1.0 - ss(0.0, 0.014, e))
    face = 0.6 + (bid - 0.5) * 0.1 + (fu - 0.5) * (b2 - 0.5) * 0.08 + (fv - 0.5) * (b3 - 0.5) * 0.06 + fbm(X, Y, 32, 3, 141) * 0.05
    pf, _, pci, pcj, _, _ = voronoi(X, Y, 56, 143, 1.0)
    pr = hsh(pci, pcj, 146)
    pits = (1.0 - ss(0.0, 0.05 + 0.14 * pr, pf)) * (pr > 0.55) * ss(0.0, 0.25, fbm(X, Y, 6, 2, 144)) * 0.05
    sand = fbm(X, Y, 128, 2, 145)
    mortar = 0.16 + sand * 0.03
    brick = prof * face - chip * 0.16 - pits
    h = np.where(e > 0, np.maximum(brick, mortar), mortar)
    isb = (brick > mortar) & (e > 0)
    burnt = b3 > 0.86
    balb = np.where(burnt, 0.32, 0.5 + (bid - 0.5) * 0.26) + fbm(X, Y, 16, 3, 147) * 0.08 - chip * 0.05 - pits * 1.5
    alb = np.where(isb, balb, 0.78 + sand * 0.08)
    rough = np.where(isb, 0.84 + sand * 0.05, 0.95)
    return h, alb, rough


def m_tiles(X, Y):
    n = 4
    tu = X * n; tv = Y * n
    iu = np.floor(tu); iv = np.floor(tv); fu = tu - iu; fv = tv - iv
    ci = np.mod(iu.astype(np.int64), n); cj = np.mod(iv.astype(np.int64), n)
    tid = hsh(ci, cj, 81)
    e = np.minimum(np.minimum(fu, 1.0 - fu), np.minimum(fv, 1.0 - fv)) / n - 0.0035
    prof = rounded(e, 0.007)
    tilt = (fu - 0.5) * (hsh(ci, cj, 83) - 0.5) * 0.05 + (fv - 0.5) * (hsh(ci, cj, 85) - 0.5) * 0.05
    # a few tiles carry a short hairline crack running out from a chipped spot
    cxp = (iu + 0.2 + 0.6 * hsh(ci, cj, 91)) / n; cyp = (iv + 0.2 + 0.6 * hsh(ci, cj, 92)) / n
    near = 1.0 - ss(0.03, 0.09, np.sqrt((X - cxp) ** 2 + (Y - cyp) ** 2))
    cr = np.abs(perlin(X * 24, Y * 24, 24, 24, 87) + perlin(X * 96, Y * 96, 96, 96, 86) * 0.12)
    crack = (1.0 - ss(0.0, 0.035, cr)) * near * (tid > 0.72)
    chip = ss(0.35, 0.7, fbm(X, Y, 32, 2, 88)) * (1.0 - ss(0.0, 0.01, e))
    sand = fbm(X, Y, 128, 2, 89)
    grout = 0.12 + sand * 0.02
    tile = prof * (0.5 + tilt) - crack * 0.12 - chip * 0.2
    h = np.where(e > 0, np.maximum(tile, grout), grout)
    ist = (tile > grout) & (e > 0)
    smudge = fbm(X, Y, 8, 4, 90)
    alb = np.where(ist, 0.76 + (tid - 0.5) * 0.1 + smudge * 0.06 - crack * 0.3, 0.42 + sand * 0.06)
    rough = np.where(ist, 0.3 + smudge * 0.22 + crack * 0.3, 0.9)
    return h, alb, rough


def m_metal(X, Y):
    ps = 0.5
    pu = X * 2; pv = Y * 2
    iu = np.floor(pu); iv = np.floor(pv); fu = pu - iu; fv = pv - iv
    ci = np.mod(iu.astype(np.int64), 2); cj = np.mod(iv.astype(np.int64), 2)
    pid = hsh(ci, cj, 3); kind = np.floor(hsh(ci, cj, 4) * 3)
    lx = fu * ps; ly = fv * ps
    e = np.minimum(np.minimum(lx, ps - lx), np.minimum(ly, ps - ly))
    prof = rounded(e - 0.003, 0.004)
    # rivets along every edge
    ins, nr, rr = 0.02, 7, 0.0062
    sp = (ps - 2 * ins) / (nr - 1)
    def along(t):
        k = np.clip(np.round((t - ins) / sp), 0, nr - 1)
        return t - (ins + k * sp)
    dlr = np.sqrt(np.minimum(np.abs(lx - ins), np.abs(lx - (ps - ins))) ** 2 + along(ly) ** 2)
    dtb = np.sqrt(np.minimum(np.abs(ly - ins), np.abs(ly - (ps - ins))) ** 2 + along(lx) ** 2)
    rd = np.minimum(dlr, dtb)
    rivet = np.sqrt(np.clip(1.0 - (rd / rr) ** 2, 0.0, 1.0))
    ring = (1.0 - ss(0.0, 0.0018, np.abs(rd - rr * 1.15)))
    # brushed along the panel, the direction changes from panel to panel
    flip = hsh(ci, cj, 5) > 0.5
    br1 = perlin(X * 4, Y * 300, 4, 300, 17); br2 = perlin(X * 300, Y * 4, 300, 4, 18)
    brushed = np.where(flip, br2, br1)
    # one panel in three is tread plate, one has a recessed field
    a = X * 32; b = Y * 32
    ia = np.floor(a); ib = np.floor(b); fa = a - ia - 0.5; fb = b - ib - 0.5
    alt = np.mod(ia + ib, 2) == 0
    su = np.where(alt, fa + fb, fa - fb) * 0.7071; sv = np.where(alt, fa - fb, fa + fb) * 0.7071
    lozenge = np.sqrt(np.clip(1.0 - (su / 0.36) ** 2 - (sv / 0.1) ** 2, 0.0, 1.0))
    plate = np.where(kind == 1, lozenge, 0.0) * ss(0.01, 0.02, e)
    field = np.where(kind == 2, ss(0.0, 0.004, e - 0.055), 0.0)
    scr = (1.0 - ss(0.0, 0.025, np.abs(perlin(X * 5, Y * 5, 5, 5, 23)))) * ss(0.15, 0.45, fbm(X, Y, 3, 2, 24))
    scr2 = (1.0 - ss(0.0, 0.02, np.abs(perlin(X * 9, Y * 9, 9, 9, 25)))) * ss(0.25, 0.5, fbm(X, Y, 4, 2, 26))
    scratch = np.maximum(scr, scr2)
    grime = (1.0 - ss(0.003, 0.02, e)) * 0.6 + ring * 0.3 + ss(0.2, 0.6, fbm(X, Y, 4, 3, 27)) * 0.3
    h = prof * (0.6 + plate * 0.22 - field * 0.12 + brushed * 0.006 + fbm(X, Y, 3, 2, 28) * 0.03) + rivet * 0.35 - scratch * 0.015
    alb = 0.72 + (pid - 0.5) * 0.14 + brushed * 0.05 + scratch * 0.14 - grime * 0.22 + rivet * 0.04
    rough = 0.34 + np.abs(brushed) * 0.12 + grime * 0.28 - scratch * 0.12 + plate * 0.05
    return h, alb, rough


def m_moss(X, Y):
    f1a, ea, ca, cb, oxa, oya = voronoi(X, Y, 10, 101, 1.0)
    ra = 0.38 + 0.25 * hsh(ca, cb, 103)
    domeA = np.clip(1.0 - (f1a / ra) ** 2, 0.0, 1.0) ** 0.6 * (0.6 + 0.4 * hsh(ca, cb, 104))
    f1b, eb, cc, cd, _, _ = voronoi(X, Y, 26, 105, 1.0)
    rb = 0.4 + 0.2 * hsh(cc, cd, 106)
    domeB = np.clip(1.0 - (f1b / rb) ** 2, 0.0, 1.0) ** 0.7 * (0.5 + 0.5 * hsh(cc, cd, 107))
    fibres = ridge(X, Y, 64, 2, 108)
    low = fbm(X, Y, 6, 3, 109)
    h = np.maximum(domeA * 0.8, domeB * 0.45 + 0.08) + fibres * 0.12 + low * 0.15
    tone = fbm(X, Y, 4, 3, 110)
    alb = 0.5 + (h - 0.45) * 0.45 + tone * 0.16 + fibres * 0.06
    rough = 0.95 - fibres * 0.04
    return h, alb, rough


def m_wood(X, Y):
    pv = Y * 4; row = np.floor(pv); fv = pv - row
    ri = np.mod(row.astype(np.int64), 4)
    ju = hsh(ri, 0, 5)
    gx = np.mod(X - ju, 1.0)
    pid = hsh(ri, 0, 7)
    eV = np.minimum(fv, 1.0 - fv) * 0.25 - 0.0022
    eU = np.minimum(gx, 1.0 - gx) - 0.0015
    e = np.minimum(eV, eU)
    prof = rounded(e, 0.0045)
    cup = (2.0 * fv - 1.0) ** 2 * 0.06
    # the grain: growth rings cut lengthwise, bent round the knots
    kx = hsh(ri, 1, 13); ky = 0.3 + 0.4 * hsh(ri, 2, 13)
    dxk = wrap(X - kx); dyk = (fv - ky) * 0.25
    dk = np.sqrt(dxk * dxk + dyk * dyk)
    has_knot = hsh(ri, 3, 13) > 0.3
    knot = (1.0 - ss(0.006, 0.016, dk)) * has_knot
    bend = np.where(has_knot, 0.012 / (dk + 0.012), 0.0)
    rc = fv * 5.0 + perlin(X * 2, Y * 4, 2, 4, 11) * 0.7 + perlin(X * 8, Y * 8, 8, 8, 12) * 0.08 + bend * 1.5 + pid * 3.0
    lines = 1.0 - np.abs((rc * 3.0) % 1.0 - 0.5) * 2.0
    late = ss(0.72, 0.96, lines)
    pores = ss(0.6, 0.9, perlin(X * 64, Y * 512, 64, 512, 14) * 0.5 + 0.5) * 0.5
    # two nails at each end of the plank
    nd = np.minimum(np.sqrt(wrap(X - ju - 0.018) ** 2 + ((fv - 0.27) * 0.25) ** 2), np.sqrt(wrap(X - ju - 0.018) ** 2 + ((fv - 0.73) * 0.25) ** 2))
    nd = np.minimum(nd, np.minimum(np.sqrt(wrap(X - ju + 0.018) ** 2 + ((fv - 0.27) * 0.25) ** 2), np.sqrt(wrap(X - ju + 0.018) ** 2 + ((fv - 0.73) * 0.25) ** 2)))
    nail = np.sqrt(np.clip(1.0 - (nd / 0.0042) ** 2, 0.0, 1.0))
    nring = 1.0 - ss(0.0, 0.004, nd - 0.0042)
    h = prof * (0.6 - cup + late * 0.035 - pores * 0.01 + fbm(X, Y, 64, 2, 15) * 0.008 - knot * 0.04) + nail * 0.12
    alb = 0.62 + (pid - 0.5) * 0.22 - late * 0.17 - knot * 0.32 - pores * 0.05 - nring * (1.0 - nail) * 0.12 + nail * 0.05
    alb = np.where(e > 0, alb, 0.15)
    rough = 0.72 + late * 0.06 - nail * 0.35
    return h, alb, rough


def m_grate(X, Y):
    n = 8
    fu = X * n - np.floor(X * n) - 0.5; fv = Y * n - np.floor(Y * n) - 0.5
    rb = 0.17
    px = np.sqrt(np.clip(1.0 - (fv / rb) ** 2, 0.0, 1.0))
    py = np.sqrt(np.clip(1.0 - (fu / (rb * 0.9)) ** 2, 0.0, 1.0))
    top = np.where(px > 0, 0.45 + 0.55 * px, -1.0)
    under = np.where(py > 0, 0.2 + 0.5 * py, -1.0)
    floor = -0.7 + fbm(X, Y, 16, 2, 121) * 0.05
    h = np.maximum(np.maximum(top, under), floor)
    wear = ss(0.0, 0.6, fbm(X, Y, 16, 3, 123) * 0.5 + 0.5)
    bar = h > -0.6
    alb = np.where(bar, 0.6 + wear * 0.18 + np.maximum(px, py) * 0.06, 0.1 + fbm(X, Y, 8, 2, 125) * 0.04)
    rough = np.where(bar, 0.45 - wear * 0.15 * np.maximum(px, py), 0.85)
    return h, alb, rough


# name -> (layer index, design, ambient occlusion distance in tiles, relief over the old bump,
#          the deepest relief that is still believable for the material, in tiles)
LAYERS = {
    'rock': (0, m_rock, 0.04, 1.2, 0.07),
    'strata': (1, m_strata, 0.04, 1.2, 0.07),
    'metal': (2, m_metal, 0.015, 1.25, 0.035),
    'wood': (3, m_wood, 0.02, 1.15, 0.035),
    'tiles': (6, m_tiles, 0.02, 1.2, 0.03),
    'basalt': (7, m_basalt, 0.045, 1.25, 0.06),
    'moss': (8, m_moss, 0.04, 1.1, 0.07),
    'grate': (10, m_grate, 0.03, 1.2, 0.07),
    'brick': (11, m_brick, 0.03, 1.2, 0.06),
    'cliff': (12, m_cliff, 0.035, 1.2, 0.08),
}


# ---------------------------------------------------------------- relief strength
def slope512(h512, a):
    """Mean |normal xy| of the 512 map the game would get from heights h512 scaled by a (tile units)."""
    z = h512 * a
    dx = (np.roll(z, -1, 1) - np.roll(z, 1, 1)) * (N_OUT / 2.0)
    dy = (np.roll(z, -1, 0) - np.roll(z, 1, 0)) * (N_OUT / 2.0)
    inv = 1.0 / np.sqrt(dx * dx + dy * dy + 1.0)
    return float(np.mean(np.sqrt(dx * dx + dy * dy) * inv))


def fit(f, target, lo, hi):
    for _ in range(40):
        mid = math.sqrt(lo * hi)
        if f(mid) < target:
            lo = mid
        else:
            hi = mid
    return math.sqrt(lo * hi)


def down(a, k):
    s = a.shape
    return a.reshape(s[0] // k, k, s[1] // k, k, *s[2:]).mean(axis=(1, 3))


# ---------------------------------------------------------------- Blender
def grid_mesh(z, abr):
    m = z.shape[0]
    step = 1.0 / GRID
    ys, xs = np.mgrid[0:m, 0:m]
    co = np.empty((m * m, 3), np.float32)
    co[:, 0] = (xs.ravel() - BORDER) * step
    co[:, 1] = (ys.ravel() - BORDER) * step
    co[:, 2] = z.ravel()
    idx = np.arange(m * m, dtype=np.int32).reshape(m, m)
    quads = np.stack([idx[:-1, :-1].ravel(), idx[:-1, 1:].ravel(), idx[1:, 1:].ravel(), idx[1:, :-1].ravel()], 1).ravel()
    nq = (m - 1) * (m - 1)
    me = bpy.data.meshes.new('relief')
    me.vertices.add(m * m)
    me.vertices.foreach_set('co', co.ravel())
    me.loops.add(nq * 4)
    me.loops.foreach_set('vertex_index', quads)
    me.polygons.add(nq)
    me.polygons.foreach_set('loop_start', np.arange(0, nq * 4, 4, dtype=np.int32))
    try:
        me.polygons.foreach_set('loop_total', np.full(nq, 4, np.int32))
    except (AttributeError, TypeError, RuntimeError):
        pass
    me.update(calc_edges=True)
    try:
        me.shade_smooth()
    except AttributeError:
        me.polygons.foreach_set('use_smooth', np.ones(nq, bool))
    at = me.attributes.new('abr', 'FLOAT_COLOR', 'POINT')
    rgba = np.ones((m * m, 4), np.float32); rgba[:, :3] = abr.reshape(-1, 3)
    at.data.foreach_set('color', rgba.ravel())
    ob = bpy.data.objects.new('relief', me)
    bpy.context.scene.collection.objects.link(ob)
    return ob


def relief_material(ao_dist):
    mat = bpy.data.materials.new('relief')
    try:
        mat.use_nodes = True
    except AttributeError:
        pass
    nt = mat.node_tree; nodes = nt.nodes; nodes.clear()
    out = nodes.new('ShaderNodeOutputMaterial')
    em = nodes.new('ShaderNodeEmission'); em.inputs['Strength'].default_value = 1.0
    at = nodes.new('ShaderNodeAttribute'); at.attribute_name = 'abr'
    sep = nodes.new('ShaderNodeSeparateColor')
    comb = nodes.new('ShaderNodeCombineColor')
    ao = nodes.new('ShaderNodeAmbientOcclusion')
    ao.samples = 16; ao.only_local = True; ao.inside = False
    ao.inputs['Distance'].default_value = ao_dist
    nt.links.new(at.outputs['Color'], sep.inputs[0])
    nt.links.new(sep.outputs[0], comb.inputs[0])
    nt.links.new(sep.outputs[1], comb.inputs[1])
    nt.links.new(ao.outputs['AO'], comb.inputs[2])
    nt.links.new(comb.outputs[0], em.inputs['Color'])
    nt.links.new(em.outputs[0], out.inputs['Surface'])
    return mat


def target_plane(z0, img):
    me = bpy.data.meshes.new('plane')
    me.from_pydata([(0, 0, z0), (1, 0, z0), (1, 1, z0), (0, 1, z0)], [], [(0, 1, 2, 3)])
    uv = me.uv_layers.new(name='uv')
    uv.data.foreach_set('uv', np.array([0, 0, 1, 0, 1, 1, 0, 1], np.float32))
    mat = bpy.data.materials.new('plane')
    try:
        mat.use_nodes = True
    except AttributeError:
        pass
    nodes = mat.node_tree.nodes; nodes.clear()
    nodes.new('ShaderNodeOutputMaterial')
    tn = nodes.new('ShaderNodeTexImage'); tn.image = img
    nodes.active = tn
    me.materials.append(mat)
    ob = bpy.data.objects.new('plane', me)
    bpy.context.scene.collection.objects.link(ob)
    return ob, tn


def bake(kind, img, node, samples, extrusion):
    node.image = img
    bpy.context.scene.cycles.samples = samples
    bpy.ops.object.bake(type=kind, use_selected_to_active=True, cage_extrusion=extrusion, max_ray_distance=0.0,
                        margin=0, use_clear=True, normal_space='TANGENT', normal_r='POS_X', normal_g='POS_Y', normal_b='POS_Z')
    buf = np.empty(img.size[0] * img.size[1] * 4, np.float32)
    img.pixels.foreach_get(buf)
    return buf.reshape(img.size[1], img.size[0], 4)


def new_image(name, n):
    img = bpy.data.images.new(name, n, n, alpha=False, float_buffer=True)
    try:
        img.colorspace_settings.name = 'Non-Color'
    except TypeError:
        pass
    return img


def scale_mean(a, target, lo, hi):
    """a scaled (and clamped) to the mean target."""
    k = 1.0
    for _ in range(12):
        b = np.clip(a * k, lo, hi)
        m = float(b.mean())
        if abs(m - target) < 1e-4:
            break
        k *= target / max(m, 1e-6)
    return np.clip(a * k, lo, hi)


def gamma_mean(a, target):
    lo, hi = 0.05, 20.0
    for _ in range(40):
        g = math.sqrt(lo * hi)
        if float(np.mean(a ** g)) > target:
            lo = g
        else:
            hi = g
    return a ** math.sqrt(lo * hi)


def bake_layer(name, stats, out_dir):
    idx, design, ao_dist, boost, rmax = LAYERS[name]
    st = stats[str(idx)]
    t0 = time.time()
    m = GRID + 2 * BORDER + 1
    c = (np.arange(m) - BORDER) / GRID
    X, Y = np.meshgrid(c, c)
    h, alb, rough = design(X, Y)
    # the relief: as strong as the old bump, a little more
    inner = h[BORDER:BORDER + GRID, BORDER:BORDER + GRID]
    h512 = down(inner, SS)
    target = st['slope'] * boost
    a = fit(lambda k: slope512(h512, k), target, 1e-5, 10.0)
    span = float(inner.max() - inner.min())
    if a * span > rmax:
        # flat things stay flat (tiles, planks, plates): their relief is in the edges, not everywhere
        a = rmax / span
        target = slope512(h512, a)
    z = (h - float(inner.min())) * a
    abr = np.stack([np.clip(alb, 0, 1), np.clip(rough, 0, 1), np.zeros_like(alb)], -1)
    t1 = time.time()

    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.render.engine = 'CYCLES'
    sc.cycles.device = 'CPU'
    sc.cycles.max_bounces = 0
    sc.cycles.diffuse_bounces = 0
    sc.cycles.glossy_bounces = 0
    sc.cycles.use_denoising = False
    relief = grid_mesh(z, abr)
    relief.data.materials.append(relief_material(ao_dist))
    z0 = float(z.min()) - 0.01
    img_n = new_image('normal', GRID)
    img_c = new_image('surface', GRID)
    plane, node = target_plane(z0, img_n)
    for o in sc.objects:
        o.select_set(False)
    relief.select_set(True); plane.select_set(True)
    bpy.context.view_layer.objects.active = plane
    ext = float(z.max()) - z0 + 0.02
    nrm = bake('NORMAL', img_n, node, 4, ext)
    t2 = time.time()
    surf = bake('EMIT', img_c, node, 12, ext)
    t3 = time.time()

    # down to the game's size: normals averaged and renormalised
    n = down(nrm[:, :, :3].astype(np.float64) * 2.0 - 1.0, SS)
    n /= np.linalg.norm(n, axis=2, keepdims=True)
    # the bump exactly as wanted (scaling the slopes is scaling the height)
    sx = -n[:, :, 0] / np.maximum(n[:, :, 2], 0.05); sy = -n[:, :, 1] / np.maximum(n[:, :, 2], 0.05)
    def slope_of(k):
        l = np.sqrt((sx * k) ** 2 + (sy * k) ** 2)
        return float(np.mean(l / np.sqrt(l * l + 1.0)))
    k = min(1.4, max(0.7, fit(slope_of, target, 0.2, 5.0)))
    nx = -sx * k; ny = -sy * k
    inv = 1.0 / np.sqrt(nx * nx + ny * ny + 1.0)
    nx *= inv; ny *= inv
    s = down(surf[:, :, :3].astype(np.float64), SS)
    albedo = scale_mean(s[:, :, 0], st['alb'], 0.0, 1.0)
    rgh = scale_mean(s[:, :, 1], st['rough'], 0.02, 1.0)
    cav = gamma_mean(np.clip(s[:, :, 2], 0.02, 1.0), max(0.55, st['cav'] - 0.035))
    hh = down(inner, SS)
    hh = (hh - hh.min()) / max(float(hh.max() - hh.min()), 1e-9)

    from PIL import Image
    def u8(v):
        return (np.clip(v, 0.0, 1.0) * 255.0 + 0.5).astype(np.uint8)
    Image.fromarray(np.stack([u8(nx * 0.5 + 0.5), u8(ny * 0.5 + 0.5), u8(hh)], -1), 'RGB').save(
        os.path.join(out_dir, name + '_n.jpg'), quality=95, subsampling=0, optimize=True)
    Image.fromarray(np.stack([u8(albedo), u8(rgh), u8(cav)], -1), 'RGB').save(
        os.path.join(out_dir, name + '_c.jpg'), quality=95, subsampling=0, optimize=True)
    # a lit preview for checking by eye
    L = np.array([-0.45, 0.55, 0.7]); L /= np.linalg.norm(L)
    nz = np.sqrt(np.maximum(0.0, 1.0 - nx * nx - ny * ny))
    lit = albedo * (0.3 * cav + 0.75 * np.maximum(0.0, nx * L[0] + ny * L[1] + nz * L[2]))
    Image.fromarray(u8(lit), 'L').save(os.path.join(out_dir, name + '_preview.png'))
    print('material %s: relief %.4f tile (x%.2f fix), slope %.3f, alb %.3f rough %.3f cav %.3f: model %.0fs, normals %.0fs, surface %.0fs'
          % (name, a, k, target, albedo.mean(), rgh.mean(), cav.mean(), t1 - t0, t2 - t1, t3 - t2), flush=True)


def main(argv):
    stats = json.load(open(argv[0]))
    out_dir = argv[1]
    os.makedirs(out_dir, exist_ok=True)
    names = argv[2].split(',') if len(argv) > 2 else list(LAYERS)
    for nm in names:
        bake_layer(nm.strip(), stats, out_dir)


if __name__ == '__main__':
    main(sys.argv[1:])
