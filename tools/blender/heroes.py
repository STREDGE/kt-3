"""
The eight heroes (two teams x four skins), modelled in Blender and exported for the game.

    /opt/bpyenv/bin/python tools/blender/heroes.py [out.k3m] [--only 1.0,1.3] [--preview DIR]

Every hero has six rigid parts the game animates around their pivots (as before): the body
(with the head and everything fixed to it), the eyes (they blink by squashing), the arms
(swinging at the shoulders) and the feet (stepping at the hips). Pivots and sizes match the
game's rig; the models are built at full resolution (subdivided, melted blobs, sculpted
relief), then reduced to a phone budget, and Cycles bakes their ambient occlusion into the
vertex colours. Mesh names in the pack: "<team>.<skin>.<part>".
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

MB = 1.0 / 0.575  # metaball radius for a blob of surface radius 1


def G(x, y, z):
    """Game coordinates (y up, z towards the face) to Blender's."""
    return (x, -z, y)


def GS(x, y, z):
    return (x, z, y)


# ------------------------------------------------------------------ mesh tools in game space
def vco(ob):
    me = ob.data
    co = np.empty(len(me.vertices) * 3, np.float64); me.vertices.foreach_get('co', co)
    co = co.reshape(-1, 3)
    return np.stack([co[:, 0], co[:, 2], -co[:, 1]], 1)


def vnor(ob):
    me = ob.data
    n = np.empty(len(me.vertices) * 3, np.float64); me.vertices.foreach_get('normal', n)
    n = n.reshape(-1, 3)
    return np.stack([n[:, 0], n[:, 2], -n[:, 1]], 1)


def set_co(ob, P):
    q = np.stack([P[:, 0], -P[:, 2], P[:, 1]], 1).astype(np.float32)
    ob.data.vertices.foreach_set('co', q.ravel())
    ob.data.update()


def deform(ob, fn):
    """Moves every vertex: fn(P, N) -> new P (game space)."""
    k3m.apply_all(ob)
    set_co(ob, fn(vco(ob), vnor(ob)))
    return ob


def paint(ob, fn):
    """Per-vertex tint multipliers fn(P, N) -> (n, 3), stored as the 'tint' colour attribute."""
    me = ob.data
    t = np.clip(fn(vco(ob), vnor(ob)), 0.0, 4.0)
    if 'tint' in me.color_attributes:
        me.color_attributes.remove(me.color_attributes['tint'])
    ca = me.color_attributes.new('tint', 'FLOAT_COLOR', 'POINT')
    rgba = np.ones((len(t), 4), np.float32); rgba[:, :3] = t
    ca.data.foreach_set('color', rgba.ravel())
    return ob


def vnoise3(P, freq, seed=0):
    """Smooth value noise in 0..1 at game-space points."""
    p = P * freq + seed * 17.13
    i = np.floor(p).astype(np.int64); f = p - i
    u = f * f * (3 - 2 * f)

    def h(ix, iy, iz):
        n = (ix * 374761393 + iy * 668265263 + iz * 1442695041 + seed * 977) & 0xFFFFFFFF
        n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
        return ((n ^ (n >> 16)) & 0xFFFFFF) / 16777215.0

    r = 0.0
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                w = (u[:, 0] if dx else 1 - u[:, 0]) * (u[:, 1] if dy else 1 - u[:, 1]) * (u[:, 2] if dz else 1 - u[:, 2])
                r = r + w * h(i[:, 0] + dx, i[:, 1] + dy, i[:, 2] + dz)
    return r


def fbm3(P, freq, seed=0, oct=3):
    s = 0.0; a = 1.0; t = 0.0
    for k in range(oct):
        s = s + a * vnoise3(P, freq * (2.03 ** k), seed + k * 31)
        t += a; a *= 0.5
    return s / t


def finish(ob, budget, sharp=None):
    """Applies everything, reduces to about [budget] triangles, sets the shading."""
    k3m.apply_all(ob)
    n = k3m.tris(ob)
    if n > budget:
        k3m.decimate(ob, budget / n)
        k3m.apply_all(ob)
    if sharp is None:
        ob.data.shade_smooth()
    else:
        k3m.sharp(ob, sharp)
    return ob


def smooth_sphere(name, r, m, loc, scale=(1, 1, 1), seg=48, rings=24):
    return k3m.sphere(name, r, m, seg, rings, loc=G(*loc), scale=GS(*scale))


def blob(name, elems, m, res=0.008):
    """Metaball blobs in game space: (x, y, z, surface radius[, (sx, sy, sz)])."""
    out = []
    for e in elems:
        x, y, z, r = e[:4]
        if len(e) > 4:
            sx, sy, sz = e[4]
            out.append((*G(x, y, z), r * MB, 'ELLIPSOID', GS(sx, sy, sz)))
        else:
            out.append((*G(x, y, z), r * MB))
    return k3m.metaballs(name, out, m, res=res)


def curve_tube(name, pts, r, m, seg=10, radii=None, caps=True):
    return k3m.tube(name, [G(*p) for p in pts], r, m, seg=seg, radii=radii, caps=caps)


def arc_pts(c, rx, ry, a0, a1, n, z):
    return [(c[0] + rx * math.cos(a), c[1] + ry * math.sin(a), z) for a in np.linspace(a0, a1, n)]


def on_surface(ob, x, y, zguess=1.0):
    """The front-most z of a body at (x, y): casts a ray from the front (game -z direction)."""
    o = Vector(G(x, y, zguess)); d = Vector(G(0, 0, -1)) - Vector(G(0, 0, 0))
    dg = bpy.context.evaluated_depsgraph_get()
    ok, loc, nor, idx = ob.evaluated_get(dg).ray_cast(ob.matrix_world.inverted() @ o, d)
    if not ok:
        return None
    w = ob.matrix_world @ loc
    return -w.y


# ------------------------------------------------------------------ shared features
def eyes(cx, cy, cz, sep, r, iris, depth=0.8, tall=1.15, pupil=0x060A0E, ring=None, lashes=None):
    """Two eyes: white, a coloured iris lens with a darker rim, the pupil, two glints."""
    white = gmat('eyewhite', 0xF6F6F2, Lay.SMOOTH, 0.16, uv='smooth', uvs=4.0)
    irm = gmat('iris%06x' % iris, iris, Lay.SMOOTH, 0.12, uv='smooth', uvs=6.0)
    rim = gmat('irisrim%06x' % (ring or 0), ring if ring is not None else max(0, iris - 0x0C0C0C) & 0xFFFFFF, Lay.SMOOTH, 0.12)
    pum = gmat('pupil', pupil, Lay.SMOOTH, 0.08)
    hl = gmat('glint', 0xFFFFFF, Lay.SMOOTH, 0.2, 1.0, 0.0, Mode.UNLIT)
    objs = []
    for s in (-1, 1):
        x = cx + s * sep
        objs.append(smooth_sphere('sclera', r, white, (x, cy, cz), (1, tall, depth), 40, 24))
        fz = cz + r * depth
        # the iris sits on the eye's curve, a little proud of it like a cornea
        objs.append(smooth_sphere('irisrim', r * 0.6, rim, (x, cy - r * 0.04, fz - r * 0.2), (1, 1.12, 0.34), 40, 14))
        objs.append(smooth_sphere('iris', r * 0.5, irm, (x, cy - r * 0.04, fz - r * 0.155), (1, 1.12, 0.34), 40, 14))
        objs.append(smooth_sphere('pupil', r * 0.27, pum, (x, cy - r * 0.05, fz - r * 0.07), (1, 1.15, 0.3), 32, 12))
        objs.append(smooth_sphere('glint', r * 0.15, hl, (x + s * 0 + r * 0.2, cy + r * 0.28, fz + r * 0.02), (1, 1, 0.35), 16, 8))
        objs.append(smooth_sphere('glint2', r * 0.07, hl, (x - r * 0.14, cy - r * 0.2, fz + r * 0.0), (1, 1, 0.35), 12, 6))
        if lashes:
            lm = gmat('lash', lashes, Lay.SMOOTH, 0.5)
            pts = []
            # from the inner corner over the top of the eye to the outer corner
            for a in np.linspace(math.radians(160), math.radians(22), 9):
                pts.append((x + s * r * 1.03 * math.cos(a), cy + r * tall * 1.0 * math.sin(a), cz + r * depth * 0.55 * math.sin(a) + r * 0.15))
            objs.append(curve_tube('lash', pts, r * 0.07, lm, 8, radii=[r * 0.03, r * 0.06, r * 0.08, r * 0.09, r * 0.09, r * 0.09, r * 0.1, r * 0.09, r * 0.07]))
            # a flick at the outer corner
            ox = x + s * r * 0.98; oy = cy + r * tall * 0.38
            objs.append(curve_tube('flick', [(ox, oy, cz + r * 0.3), (ox + s * r * 0.35, oy + r * 0.28, cz + r * 0.22)], r * 0.05, lm, 6,
                                   radii=[r * 0.07, r * 0.02]))
    return k3m.join('eyes', objs)


def smile(cx, cy, z_of, w, h, r, rgb):
    """A small curved mouth laid on a surface: z_of(x, y) gives the surface depth."""
    m = gmat('mouth%06x' % rgb, rgb, Lay.SMOOTH, 0.35)
    pts = []
    for t in np.linspace(-1, 1, 11):
        x = cx + t * w; y = cy - h * (1 - t * t)
        pts.append((x, y, z_of(x, y) + r * 0.2))
    radii = [r * (0.45 + 0.55 * (1 - abs(t) ** 2)) for t in np.linspace(-1, 1, 11)]
    return curve_tube('mouth', pts, r, m, 8, radii=radii)


# ------------------------------------------------------------------ Ion: a blob of living plasma
def ion():
    plasma = gmat('plasma', 0x3FD8FF, Lay.SMOOTH, 0.2, 0.16, 0.0, Mode.CORE, uv='smooth', uvs=2.5)
    plasma2 = gmat('plasma2', 0x3FD8FF, Lay.SMOOTH, 0.2, 0.2, 0.0, Mode.CORE, uv='smooth', uvs=2.5)
    foot = gmat('plasmafoot', 0x2AB0E8, Lay.SMOOTH, 0.25, 0.12, 0.0, Mode.CORE, uv='smooth', uvs=2.5)
    body = blob('body', [
        (0, 0.43, 0, 0.34, (1.0, 1.1, 0.9)),
        (0, 0.24, 0.02, 0.27, (1.12, 0.8, 1.0)),
        # a crest of plasma licking up and curling back like a flame
        (0, 0.74, -0.03, 0.1),
        (0.01, 0.83, -0.07, 0.068),
        (0.0, 0.9, -0.13, 0.045),
        (-0.01, 0.93, -0.19, 0.03),
        (0.11, 0.73, 0.0, 0.065),
        (0.16, 0.79, -0.03, 0.04),
        (0.19, 0.83, -0.07, 0.025),
        (-0.1, 0.72, 0.01, 0.055),
        (-0.15, 0.77, -0.02, 0.034),
    ], plasma, res=0.006)

    def ripples(P, N):
        # living plasma: slow swells over the skin
        n = fbm3(P, 9.0, 3) - 0.5
        return P + N * (n * 0.012)[:, None]
    deform(body, ripples)
    mouth = smile(0.0, 0.405, lambda x, y: (on_surface(body, x, y) or 0.3), 0.05, 0.018, 0.0075, 0x0A2E44)
    body = k3m.join('body', [body, mouth])
    body = finish(body, 7000)

    def veins(P, N):
        a = np.arctan2(P[:, 0], P[:, 2])
        sw = 0.5 + 0.5 * np.sin(a * 5.0 + P[:, 1] * 16.0 + fbm3(P, 6.0, 5) * 6.0)
        hot = np.clip((P[:, 1] - 0.55) / 0.35, 0, 1)
        k = 0.86 + 0.3 * sw ** 3 + 0.35 * hot
        return np.stack([k * 1.25, k, k], 1)
    paint(body, veins)
    eye = eyes(0.0, 0.52, 0.255, 0.115, 0.085, 0x1E5C8C, ring=0x0E2A44)
    eye = finish(eye, 2400)
    arms = []
    for s in (-1, 1):
        px = s * 0.32
        a = blob('arm', [(px + s * 0.01, 0.41, 0.0, 0.05), (px + s * 0.05, 0.36, 0.015, 0.055), (px + s * 0.065, 0.33, 0.04, 0.03)], plasma2, res=0.005)
        arms.append(finish(a, 700))
    feet = []
    for s in (-1, 1):
        px = s * 0.13
        f = blob('foot', [(px, 0.05, 0.04, 0.085, (1.15, 0.62, 1.35)), (px + s * 0.01, 0.045, 0.11, 0.05, (1.1, 0.7, 1.0))], foot, res=0.005)
        feet.append(finish(f, 700))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ Nova: a living quartz crystal
def crystal(name, m, r, y0, y1, y2, y3, tilt=(0, 0, 0), at=(0, 0, 0), sides=6, jitter=0.12, seed=1, rot=math.pi / 6):
    """A doubly terminated quartz: point at y0, prism from y1 to y2 (radius r), point at y3."""
    rng = np.random.default_rng(seed)
    bm = bmesh.new()
    ks = [1 + rng.uniform(-jitter, jitter) for _ in range(sides)]
    def ring(y, k):
        return [bm.verts.new(G(math.cos(2 * math.pi * i / sides + rot) * r * ks[i] * k, y, math.sin(2 * math.pi * i / sides + rot) * r * ks[i] * k)) for i in range(sides)]
    bot = bm.verts.new(G(rng.uniform(-0.1, 0.1) * r, y0, rng.uniform(-0.1, 0.1) * r))
    a = ring(y1, 1.0); b = ring(y2, 1.04)
    top = bm.verts.new(G(rng.uniform(-0.12, 0.12) * r, y3, rng.uniform(-0.12, 0.12) * r))
    for i in range(sides):
        j = (i + 1) % sides
        bm.faces.new((bot, a[j], a[i]))
        bm.faces.new((a[i], a[j], b[j], b[i]))
        bm.faces.new((b[i], b[j], top))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = k3m.from_bm(name, bm, m, smooth=False)
    ob.rotation_euler = (tilt[0], tilt[2], tilt[1])
    ob.location = G(*at)
    k3m.bevel(ob, width=r * 0.05, segments=2, angle=10)
    return ob


def nova():
    q = gmat('quartz', 0xF4DCFF, Lay.ICE, 0.08, 0.2, 0.0, Mode.CORE, uvs=2.0)
    q2 = gmat('quartz2', 0xD8B8FF, Lay.ICE, 0.1, 0.2, 0.0, Mode.CORE, uvs=2.0)
    q3 = gmat('quartz3', 0xE8C8FF, Lay.ICE, 0.1, 0.2, 0.0, Mode.CORE, uvs=2.0)
    parts = [crystal('main', q, 0.26, 0.08, 0.3, 0.62, 0.98, seed=3, jitter=0.07, rot=math.pi / 2)]
    # small crystals growing from its shoulders and its foot
    for (x, y, z, r, h, tz, tx, sd) in [(-0.19, 0.6, -0.06, 0.06, 0.26, 0.45, -0.15, 5), (0.2, 0.57, -0.08, 0.05, 0.22, -0.55, -0.2, 6),
                                        (0.12, 0.66, -0.14, 0.035, 0.16, -0.3, -0.5, 7), (-0.1, 0.28, -0.17, 0.04, 0.18, 0.5, -0.8, 8),
                                        (0.15, 0.3, -0.12, 0.035, 0.14, -0.7, -0.5, 9)]:
        parts.append(crystal('side', q2, r, 0.0, 0.02, h * 0.62, h, tilt=(tx, 0, tz), at=(x, y, z), seed=sd))
    body = k3m.join('body', parts)
    body = finish(body, 3000, sharp=25)

    def glow(P, N):
        k = 0.82 + 0.3 * np.clip((P[:, 1] - 0.1) / 0.85, 0, 1) + 0.08 * (fbm3(P, 10, 2) - 0.5)
        return np.stack([k, k * 0.97, k], 1)
    paint(body, glow)
    eye = finish(eyes(0.0, 0.56, 0.2, 0.1, 0.075, 0x5A2A8A, ring=0x2A0E44), 2400)
    arms = []
    for s in (-1, 1):
        px = s * 0.28
        a1 = crystal('arm', q3, 0.04, 0.0, 0.02, 0.12, 0.21, tilt=(0, 0, math.pi + s * 0.35), at=(px + s * 0.03, 0.5, 0), seed=11 + s)
        a2 = crystal('arm2', q3, 0.022, 0.0, 0.01, 0.07, 0.12, tilt=(0.4, 0, math.pi + s * 0.9), at=(px + s * 0.05, 0.47, 0.02), seed=13 + s)
        arms.append(finish(k3m.join('arm', [a1, a2]), 600, sharp=25))
    feet = []
    for s in (-1, 1):
        px = s * 0.1
        f = crystal('foot', gmat('quartzfoot', 0xD8B8F0, Lay.ICE, 0.1, 0.15, 0.0, Mode.CORE), 0.06, 0.14, 0.12, 0.05, 0.0, at=(px, 0.0, 0.01), seed=17 + s)
        feet.append(finish(f, 400, sharp=25))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ Volt: a small robot of polished metal
def rbox(name, c, h, m, bev=0.03, seg=3):
    ob = k3m.cube(name, (2 * h[0], 2 * h[2], 2 * h[1]), m, loc=G(*c))
    k3m.bevel(ob, width=bev, segments=seg, angle=30)
    return ob


def volt():
    steel = gmat('steel', 0x9AA6B8, Lay.METAL, 0.3, 0.0, 1.0)
    steel2 = gmat('steel2', 0xB8C2D0, Lay.METAL, 0.28, 0.0, 1.0)
    dark = gmat('gunmetal', 0x5A6474, Lay.METAL, 0.35, 0.0, 1.0)
    black = gmat('visor', 0x12161E, Lay.SMOOTH, 0.08, 0.0, 0.3)
    rubber = gmat('rubber', 0x24282E, Lay.SMOOTH, 0.7)
    amber = gmat('amber', 0xFFC43D, Lay.SMOOTH, 0.3, 0.6, 0.0, Mode.UNLIT)
    red = gmat('redlamp', 0xFF4A3A, Lay.SMOOTH, 0.2, 1.0, 0.0, Mode.UNLIT)
    cyan = gmat('cyanlamp', 0x6AF0FF, Lay.SMOOTH, 0.2, 1.0, 0.0, Mode.UNLIT)
    P = []
    # the torso: a rounded box with a recessed chest plate, vents and bolts
    torso = rbox('torso', (0, 0.36, 0), (0.25, 0.19, 0.2), steel, 0.05, 4)
    cut = k3m.cube('cut', (0.3, 0.04, 0.2), None, loc=G(0, 0.37, 0.215))
    k3m.boolean(torso, cut)
    P.append(torso)
    P.append(rbox('plate', (0, 0.37, 0.19), (0.135, 0.085, 0.012), steel2, 0.012, 2))
    for k in range(4):
        P.append(rbox('vent', (0, 0.42 - k * 0.028, 0.203), (0.09, 0.006, 0.006), dark, 0.004, 1))
    P.append(rbox('lamp', (0, 0.3, 0.203), (0.055, 0.014, 0.006), amber, 0.005, 1))
    for (x, y) in [(-0.21, 0.5), (0.21, 0.5), (-0.21, 0.22), (0.21, 0.22)]:
        b = k3m.cylinder('bolt', 0.014, 0.014, 0.012, dark, 12, loc=G(x, y, 0.2))
        b.rotation_euler = (math.pi / 2, 0, 0)
        P.append(b)
    P.append(rbox('belt', (0, 0.2, 0), (0.255, 0.018, 0.205), dark, 0.012, 2))
    # neck and the domed head with a wrap-round visor and ear discs
    P.append(k3m.cylinder('neck', 0.07, 0.07, 0.05, dark, 24, loc=G(0, 0.565, 0)))
    head = k3m.lathe('head', [(0.215, 0.0), (0.222, 0.03), (0.222, 0.08), (0.2, 0.15), (0.16, 0.2), (0.09, 0.24), (0.0, 0.252)], steel2, 48, loc=G(0, 0.555, 0))
    head.rotation_euler = (0, 0, 0)
    k3m.bevel(head, 0.006, 2, 50)
    P.append(head)
    visor = k3m.lathe('visor', [(0.226, 0.0), (0.229, 0.06), (0.214, 0.13)], black, 64, loc=G(0, 0.6, 0), cap_top=False, cap_bottom=False)
    k3m.solidify(visor, 0.01)
    vcut = k3m.cube('vcut', (0.6, 0.5, 0.4), None, loc=G(0, 0.66, -0.15))
    k3m.boolean(visor, vcut)
    P.append(visor)
    for s in (-1, 1):
        e = k3m.cylinder('ear', 0.06, 0.06, 0.03, dark, 32, loc=G(s * 0.225, 0.64, 0))
        e.rotation_euler = (0, math.pi / 2, 0)
        k3m.bevel(e, 0.006, 2, 50)
        P.append(e)
        r = k3m.torus('earring', 0.04, 0.007, cyan, 32, 8, loc=G(s * 0.242, 0.64, 0))
        r.rotation_euler = (0, math.pi / 2, 0)
        P.append(r)
    P.append(k3m.cylinder('abase', 0.03, 0.022, 0.03, dark, 16, loc=G(0, 0.81, 0)))
    P.append(k3m.cylinder('arod', 0.008, 0.008, 0.12, steel, 10, loc=G(0, 0.88, 0)))
    P.append(k3m.cylinder('aring', 0.016, 0.016, 0.01, dark, 16, loc=G(0, 0.89, 0)))
    P.append(smooth_sphere('abulb', 0.03, red, (0, 0.95, 0), (1, 1, 1), 24, 12))
    body = finish(k3m.join('body', P), 8000, sharp=40)
    # the eyes: two glowing slots on the visor
    E = []
    for s in (-1, 1):
        e = rbox('eye', (s * 0.075, 0.66, 0.226), (0.042, 0.036, 0.008), cyan, 0.012, 3)
        E.append(e)
    eye = finish(k3m.join('eyes', E), 800, sharp=40)
    arms = []
    for s in (-1, 1):
        px = s * 0.28; py = 0.44
        A = [smooth_sphere('shoulder', 0.05, dark, (px + s * 0.01, py, 0), (1, 1, 1), 24, 12),
             k3m.cylinder('upper', 0.03, 0.028, 0.1, steel, 20, loc=G(px + s * 0.02, py - 0.06, 0)),
             k3m.torus('elbow', 0.031, 0.01, dark, 24, 8, loc=G(px + s * 0.02, py - 0.115, 0)),
             k3m.cylinder('fore', 0.028, 0.032, 0.09, steel2, 20, loc=G(px + s * 0.02, py - 0.165, 0)),
             smooth_sphere('wrist', 0.03, dark, (px + s * 0.02, py - 0.215, 0), (1, 0.8, 1), 20, 10)]
        A[2].rotation_euler = (0, 0, 0)
        for (fx, fz) in [(0.0, 0.025), (-0.018, -0.018), (0.018, -0.018)]:
            f = k3m.cylinder('finger', 0.01, 0.007, 0.05, dark, 10, loc=G(px + s * 0.02 + fx, py - 0.245, fz))
            f.rotation_euler = (math.atan2(fz, 0.05) * 1.6, 0, 0)
            A.append(f)
        arms.append(finish(k3m.join('arm', A), 1200, sharp=40))
    feet = []
    for s in (-1, 1):
        px = s * 0.12; py = 0.17
        F = [smooth_sphere('hip', 0.045, dark, (px, py, 0), (1, 1, 1), 20, 10)]
        for k in range(4):
            F.append(k3m.torus('boot', 0.044 - k * 0.002, 0.009, rubber, 24, 8, loc=G(px, py - 0.035 - k * 0.022, 0)))
        F.append(k3m.cylinder('leg', 0.038, 0.04, 0.12, steel, 20, loc=G(px, py - 0.07, 0)))
        F.append(rbox('foot', (px, 0.028, 0.025), (0.06, 0.028, 0.08), steel2, 0.02, 3))
        F.append(rbox('sole', (px, 0.007, 0.025), (0.062, 0.008, 0.082), rubber, 0.006, 2))
        feet.append(finish(k3m.join('foot', F), 1200, sharp=40))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ Android: a service android with hydraulics
def android():
    shell = gmat('shell', 0xE2E6EC, Lay.SMOOTH, 0.28, 0.0, 0.2)
    joint = gmat('joint', 0x3A404A, Lay.METAL, 0.4, 0.0, 0.8)
    metal = gmat('amet', 0x5A606A, Lay.METAL, 0.3, 0.0, 1.0)
    gold = gmat('gold', 0xC0A040, Lay.METAL, 0.2, 0.0, 1.0)
    black = gmat('aface', 0x0C1016, Lay.SMOOTH, 0.06, 0.0, 0.5)
    cyan = gmat('acyan', 0x6AF0FF, Lay.SMOOTH, 0.2, 1.0, 0.0, Mode.UNLIT)
    P = []
    chest = k3m.lathe('chest', [(0.0, 0.43), (0.17, 0.435), (0.205, 0.46), (0.212, 0.5), (0.2, 0.54), (0.165, 0.575), (0.0, 0.585)], shell, 48)
    P.append(chest)
    for k, y in enumerate((0.33, 0.37, 0.405)):
        r = 0.16 + k * 0.016
        seg = k3m.lathe('abs', [(0.0, y - 0.017), (r - 0.01, y - 0.017), (r, y - 0.008), (r, y + 0.008), (r - 0.01, y + 0.017), (0.0, y + 0.017)], shell, 48)
        P.append(seg)
    P.append(k3m.cylinder('spine', 0.13, 0.15, 0.17, joint, 32, loc=G(0, 0.36, 0)))
    pelvis = k3m.lathe('pelvis', [(0.0, 0.2), (0.12, 0.2), (0.15, 0.23), (0.16, 0.27), (0.14, 0.3), (0.0, 0.305)], shell, 48)
    P.append(pelvis)
    P.append(k3m.torus('core', 0.045, 0.008, cyan, 32, 8, loc=G(0, 0.48, 0.205)))
    c = smooth_sphere('corel', 0.03, cyan, (0, 0.48, 0.2), (1, 1, 0.4), 24, 10)
    P.append(c)
    for s in (-1, 1):
        P.append(smooth_sphere('pad', 0.075, shell, (s * 0.2, 0.545, 0), (1, 0.7, 1.05), 32, 16))
    P.append(k3m.cylinder('neck', 0.045, 0.05, 0.08, joint, 24, loc=G(0, 0.6, 0)))
    for s in (-1, 1):
        p = k3m.cylinder('npist', 0.009, 0.009, 0.08, gold, 10, loc=G(s * 0.04, 0.61, -0.025))
        p.rotation_euler = (0, s * 0.25, 0)
        P.append(p)
    head = smooth_sphere('head', 0.15, shell, (0, 0.745, 0), (1, 1.06, 1.02), 48, 32)
    P.append(head)
    face = smooth_sphere('face', 0.138, black, (0, 0.75, 0.032), (1.02, 0.62, 1.0), 48, 24)
    P.append(face)
    for s in (-1, 1):
        e = k3m.cylinder('ear', 0.04, 0.04, 0.03, joint, 32, loc=G(s * 0.148, 0.745, 0))
        e.rotation_euler = (0, math.pi / 2, 0)
        k3m.bevel(e, 0.005, 2, 50)
        P.append(e)
        r = k3m.torus('earr', 0.026, 0.005, cyan, 24, 6, loc=G(s * 0.165, 0.745, 0))
        r.rotation_euler = (0, math.pi / 2, 0)
        P.append(r)
    body = finish(k3m.join('body', P), 8000, sharp=48)
    E = []
    for s in (-1, 1):
        E.append(smooth_sphere('eye', 0.023, cyan, (s * 0.055, 0.75, 0.157), (1.7, 0.7, 0.45), 24, 10))
    eye = finish(k3m.join('eyes', E), 500)
    arms = []
    for s in (-1, 1):
        px = s * 0.22; py = 0.5
        A = [smooth_sphere('sh', 0.05, metal, (px, py, 0), (1, 1, 1), 24, 12),
             k3m.cylinder('ua', 0.042, 0.037, 0.11, shell, 24, loc=G(px + s * 0.005, py - 0.07, 0)),
             smooth_sphere('el', 0.033, joint, (px + s * 0.005, py - 0.13, 0), (1, 1, 1), 20, 10),
             k3m.cylinder('fa', 0.036, 0.03, 0.1, shell, 24, loc=G(px + s * 0.005, py - 0.19, 0)),
             smooth_sphere('hand', 0.036, shell, (px + s * 0.005, py - 0.26, 0.005), (0.8, 1.15, 1.0), 24, 12),
             smooth_sphere('thumb', 0.014, shell, (px - s * 0.012, py - 0.245, 0.03), (1, 1.4, 1), 12, 8)]
        for k in (0, 1):
            a = k3m.cylinder('pist', 0.011 - k * 0.004, 0.011 - k * 0.004, 0.11 - k * 0.03, gold if k == 0 else metal, 10, loc=G(px + s * 0.005, py - 0.06 - k * 0.04, -0.045))
            A.append(a)
        arms.append(finish(k3m.join('arm', A), 1400, sharp=48))
    feet = []
    for s in (-1, 1):
        px = s * 0.09; py = 0.22
        F = [k3m.cylinder('thigh', 0.052, 0.046, 0.09, shell, 24, loc=G(px, py - 0.045, 0)),
             smooth_sphere('knee', 0.04, joint, (px, py - 0.1, 0.005), (1, 1, 1), 20, 10),
             k3m.cylinder('shin', 0.046, 0.038, 0.08, shell, 24, loc=G(px, py - 0.15, 0)),
             rbox('foot', (px, 0.022, 0.03), (0.05, 0.022, 0.075), joint, 0.02, 3),
             rbox('toe', (px, 0.028, 0.075), (0.048, 0.02, 0.03), shell, 0.016, 3)]
        feet.append(finish(k3m.join('foot', F), 1200, sharp=48))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ Spore: a real mushroom with glowing spots
def fib_cap(n, y_lo, y_hi):
    """Directions spread evenly over a band of the cap."""
    out = []
    ga = math.pi * (3 - math.sqrt(5))
    for i in range(n):
        t = (i + 0.5) / n
        out.append((ga * i, y_lo + (y_hi - y_lo) * t))
    return out


def cap_mesh(name, m, prof, seg=72, wave=0.0, nwave=5, bump=0.0, seed=1):
    """A mushroom cap from a profile [(radius, y), ...] (rim first, apex last), with a wavy rim and bumps."""
    ob = k3m.lathe(name, [(r, y) for (r, y) in prof], m, seg)
    k3m.apply_all(ob)
    P = vco(ob)
    ang = np.arctan2(P[:, 0], P[:, 2])
    rr = np.hypot(P[:, 0], P[:, 2])
    rmax = max(r for r, _ in prof)
    rim = np.clip(rr / rmax, 0, 1) ** 3
    k = 1 + wave * rim * np.sin(ang * nwave + seed)
    P[:, 0] *= k; P[:, 2] *= k
    P[:, 1] += wave * 0.5 * rim * np.cos(ang * nwave * 1.5 + seed * 2) * rmax
    set_co(ob, P)
    if bump > 0:
        deform(ob, lambda P, N: P + N * ((fbm3(P, 14.0, seed) - 0.5) * bump)[:, None])
    return ob


def gills(name, m, r0, r1, y_in, y_out, n=64, h0=0.03, h1=0.008):
    """Radial gills under a cap: thin fins from the stem to the rim."""
    bm = bmesh.new()
    for i in range(n):
        a = 2 * math.pi * (i + 0.5) / n
        ca, sa = math.cos(a), math.sin(a)
        t = 0.6 if i % 2 else 1.0
        rs = r0 + (r1 - r0) * (1 - t)
        steps = 5
        top, bot = [], []
        for k in range(steps + 1):
            u = k / steps
            r = rs + (r1 - rs) * u
            y = y_in + (y_out - y_in) * u
            h = h0 + (h1 - h0) * u
            dt = 0.0025
            top.append((r * sa, y, r * ca)); bot.append((r * sa, y - h, r * ca))
        for side in (-1, 1):
            off = (ca * 0.0018 * side, 0, -sa * 0.0018 * side)
            vt = [bm.verts.new(G(p[0] + off[0], p[1], p[2] + off[2])) for p in top]
            vb = [bm.verts.new(G(p[0] + off[0], p[1], p[2] + off[2])) for p in bot]
            for k in range(steps):
                f = (vt[k], vt[k + 1], vb[k + 1], vb[k]) if side > 0 else (vb[k], vb[k + 1], vt[k + 1], vt[k])
                bm.faces.new(f)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    return k3m.from_bm(name, bm, m, smooth=False)


def spore():
    skin = gmat('stem', 0xEDE6CC, Lay.SKIN, 0.7, uv='smooth', uvs=3.0)
    gm = gmat('gills', 0xB8A688, Lay.SKIN, 0.85, uv='smooth', uvs=4.0)
    capm = gmat('cap', 0x24907A, Lay.SKIN, 0.45, uv='smooth', uvs=2.5)
    spot = gmat('spot', 0xD8FF7A, Lay.SMOOTH, 0.4, 0.8, 0.0, Mode.UNLIT)
    under = gmat('capunder', 0xC4B494, Lay.SKIN, 0.8)
    stem = k3m.lathe('stem', [(0.0, 0.025), (0.17, 0.03), (0.215, 0.07), (0.24, 0.15), (0.236, 0.27), (0.222, 0.36), (0.19, 0.45), (0.15, 0.5), (0.0, 0.51)], skin, 64)
    k3m.subsurf(stem, 1)
    def fibres(P, N):
        a = np.arctan2(P[:, 0], P[:, 2])
        d = 0.0022 * np.sin(a * 46 + fbm3(P, 8, 4) * 5) + 0.006 * (fbm3(P * np.array([1, 0.25, 1]), 12, 6) - 0.5)
        belly = 0.012 * np.exp(-((P[:, 1] - 0.2) / 0.1) ** 2) * np.clip(P[:, 2] / 0.24, 0, 1)
        return P + N * (d + belly)[:, None]
    deform(stem, fibres)
    capo = cap_mesh('cap', capm, [(0.39, 0.455), (0.435, 0.468), (0.452, 0.505), (0.43, 0.57), (0.39, 0.64), (0.31, 0.73), (0.2, 0.81), (0.09, 0.855), (0.0, 0.868)], 72, wave=0.018, nwave=5, bump=0.014, seed=3)
    capu = k3m.lathe('capunder', [(0.0, 0.47), (0.17, 0.47), (0.39, 0.456)], under, 72, cap_top=False, cap_bottom=False)
    gl = gills('gills', gm, 0.17, 0.395, 0.468, 0.458, 72, 0.03, 0.01)
    # glowing warts on the cap
    S = []
    rng = np.random.default_rng(7)
    cap_eval = capo
    for (a, yy) in fib_cap(15, 0.0, 1.0):
        t = yy
        # a point on the cap profile by height fraction
        y = 0.5 + 0.36 * (t ** 0.8)
        rad = 0.44 * math.sqrt(max(0.0, 1 - ((y - 0.47) / 0.4) ** 2)) * 0.98
        x = rad * math.sin(a); z = rad * math.cos(a)
        n = Vector((x / 0.44, (y - 0.47) / 0.4 * 0.9, z / 0.44)).normalized()
        sz = 0.03 + 0.028 * rng.random()
        o = smooth_sphere('spot', sz, spot, (x + n.x * 0.004, y + n.y * 0.004, z + n.z * 0.004), (1, 1, 1), 20, 10)
        o.scale = GS(1, 1, 1)
        rot = Vector(G(n.x, n.y, n.z)).to_track_quat('Z', 'Y').to_matrix().to_4x4()
        o.matrix_world = Matrix.Translation(o.location) @ rot @ Matrix.Diagonal((1.0, 1.0, 0.38, 1.0))
        S.append(o)
    face = stem
    mouth = smile(0.0, 0.255, lambda x, y: (on_surface(face, x, y) or 0.23), 0.04, 0.016, 0.0065, 0x3A2A1E)
    body = k3m.join('body', [stem, capo, capu, gl, mouth] + S)
    body = finish(body, 9000)

    def shade(P, N):
        rr = np.hypot(P[:, 0], P[:, 2])
        capk = np.where(P[:, 1] > 0.5, 0.78 + 0.32 * np.clip(rr / 0.44, 0, 1) ** 1.5 + 0.14 * (fbm3(P, 9, 8) - 0.5), 1.0)
        stemk = np.where(P[:, 1] <= 0.5, 0.9 + 0.1 * np.clip(P[:, 1] / 0.4, 0, 1) + 0.06 * (fbm3(P, 20, 9) - 0.5), 1.0)
        k = capk * stemk
        t = np.stack([k, k, k], 1)
        # rosy cheeks
        for s in (-1, 1):
            d = np.sqrt((P[:, 0] - s * 0.13) ** 2 + ((P[:, 1] - 0.28) * 1.2) ** 2)
            w = np.exp(-(d / 0.04) ** 2) * (P[:, 2] > 0.1) * (P[:, 1] < 0.5)
            t[:, 1] *= 1 - 0.22 * w; t[:, 2] *= 1 - 0.18 * w
        return t
    paint(body, shade)
    eye = finish(eyes(0.0, 0.33, 0.19, 0.085, 0.065, 0x3C5A1E, ring=0x1A2A0E), 2400)
    arms = []
    for s in (-1, 1):
        px = s * 0.23
        a = blob('arm', [(px + s * 0.0, 0.3, 0.0, 0.035), (px + s * 0.03, 0.26, 0.0, 0.042), (px + s * 0.045, 0.225, 0.01, 0.045, (1.0, 1.15, 0.9))],
                 gmat('arm', 0xE4DCC0, Lay.SKIN, 0.7, uv='smooth', uvs=3.0), res=0.004)
        arms.append(finish(a, 700))
    feet = []
    for s in (-1, 1):
        px = s * 0.1
        f = blob('foot', [(px, 0.045, 0.03, 0.075, (1.2, 0.68, 1.45)), (px + s * 0.01, 0.04, 0.09, 0.045, (1.15, 0.75, 1.0))],
                 gmat('foot', 0xD8CEB0, Lay.SKIN, 0.75, uv='smooth', uvs=3.0), res=0.004)
        feet.append(finish(f, 700))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ Liana: a plump bud with leaves and a flower
def leaf(name, m, length, width, at, yaw, pitch, curl=0.25, thick=0.006, n=10, sway=True, rgb_vein=None):
    """A leaf blade with a midrib, curving along its length; built along +y then turned."""
    bm = bmesh.new()
    cols = 5
    rows = []
    for i in range(n + 1):
        t = i / n
        w = width * math.sin(math.pi * min(1.0, t * 1.05)) ** 0.8 * (1 - 0.15 * t)
        row = []
        for j in range(cols):
            u = (j / (cols - 1)) * 2 - 1
            x = u * w
            y = t * length
            z = curl * length * t * t + (abs(u) ** 2) * w * 0.35 - 0.012 * (1 - abs(u))
            row.append(bm.verts.new((x, z, y)))
        rows.append(row)
    for i in range(n):
        for j in range(cols - 1):
            bm.faces.new((rows[i][j], rows[i][j + 1], rows[i + 1][j + 1], rows[i + 1][j]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = k3m.from_bm(name, bm, m)
    k3m.solidify(ob, thick)
    k3m.subsurf(ob, 1)
    k3m.apply_all(ob)
    # turn: the blade's +z (Blender) is its length; tilt by pitch, then yaw about the up axis
    # (pitch tips the blade outwards, away from the up axis, towards where yaw points;
    #  a positive curl bends the tip back up and in, a negative one lets it droop open)
    R = Matrix.Rotation(yaw, 4, 'Z') @ Matrix.Rotation(pitch, 4, 'X')
    ob.matrix_world = Matrix.Translation(Vector(G(*at))) @ R
    k3m.apply_all(ob)
    return ob


def liana():
    bud = gmat('bud', 0x6ACB4A, Lay.SKIN, 0.55, uv='smooth', uvs=3.0)
    lf = gmat('leaf', 0x3E9A3A, Lay.SKIN, 0.6, 0.0, 0.0, Mode.SWAY, uv='sway', uvs=3.0, sway=(0.12, 0.42))
    pet = gmat('petal', 0xFF8AD0, Lay.SKIN, 0.5, 0.12, uv='smooth', uvs=3.0)
    core = gmat('pistil', 0xFFE070, Lay.SMOOTH, 0.4, 0.5, 0.0, Mode.CORE)
    stam = gmat('stamen', 0xF8F0C0, Lay.SMOOTH, 0.5)
    body = smooth_sphere('bud', 0.28, bud, (0, 0.36, 0), (1, 1.05, 0.95), 64, 40)
    k3m.apply_all(body)
    def lobes(P, N):
        a = np.arctan2(P[:, 0], P[:, 2])
        y = (P[:, 1] - 0.36) / 0.3
        k = 1 + 0.035 * np.cos(a * 8) * (1 - y ** 2).clip(0, 1) + 0.02 * (fbm3(P, 10, 2) - 0.5)
        Q = P.copy()
        Q[:, 0] *= k; Q[:, 2] *= k
        # a gentle point at the top where the flower opens
        Q[:, 1] += 0.04 * np.clip(y - 0.6, 0, 1) ** 2
        return Q
    deform(body, lobes)
    mouth = smile(0.0, 0.325, lambda x, y: (on_surface(body, x, y) or 0.26), 0.045, 0.017, 0.007, 0x1E3A14)
    L = []
    # a leafy collar under the bud, tips drooping
    for k in range(5):
        a = 2 * math.pi * k / 5 + 0.63
        L.append(leaf('sepal', lf, 0.17, 0.095, (math.sin(a) * 0.2, 0.17, math.cos(a) * 0.2), a, 1.4, curl=-0.3, thick=0.008))
    Pt = []
    # the flower the bud opens into on top: a cupped outer crown flaring at the tips ...
    for k in range(8):
        a = 2 * math.pi * k / 8 + 0.2
        Pt.append(leaf('petal', pet, 0.24, 0.13, (math.sin(a) * 0.15, 0.56, math.cos(a) * 0.15), a, 0.78, curl=-0.22, thick=0.007, n=12, sway=False))
    # ... and a closing inner ring round the heart
    for k in range(6):
        a = 2 * math.pi * (k + 0.5) / 6 + 0.2
        Pt.append(leaf('petal2', pet, 0.16, 0.095, (math.sin(a) * 0.07, 0.6, math.cos(a) * 0.07), a, 0.38, curl=0.18, thick=0.006, sway=False))
    S = [smooth_sphere('pistil', 0.045, core, (0, 0.69, 0), (1, 0.8, 1), 32, 16)]
    for k in range(9):
        a = 2 * math.pi * k / 9
        tip = (math.sin(a) * 0.06, 0.77, math.cos(a) * 0.06)
        S.append(curve_tube('stamen', [(0, 0.68, 0), (tip[0] * 0.55, 0.735, tip[2] * 0.55), tip], 0.004, stam, 6))
        S.append(smooth_sphere('anther', 0.012, core, tip, (1, 1, 1), 12, 6))
    # the liana: a vine tendril springing from the back of the bud and curling into a spiral
    tp = []
    for i in range(14):
        t = i / 13
        tp.append((0.02 * math.sin(t * 2.5), 0.5 + 0.3 * t, -0.25 - 0.06 * t * t))
    cx, cy, cz = tp[-1][0], tp[-1][1], tp[-1][2] - 0.055
    for i in range(1, 30):
        th = i / 29 * 2.6 * math.pi
        rr = 0.055 * (1 - 0.8 * i / 29)
        tp.append((tp[13][0], cy + rr * math.sin(th), cz + rr * math.cos(th)))
    tr = [0.013 * (1 - 0.75 * i / (len(tp) - 1)) for i in range(len(tp))]
    S.append(curve_tube('tendril', tp, 0.013, lf, 10, radii=tr))
    for k, (t0, side) in enumerate(((5, 1), (10, -1))):
        q = tp[t0]
        S.append(leaf('tleaf', lf, 0.08, 0.045, q, side * math.pi / 2 + math.pi, 1.1, curl=0.15, thick=0.005))
    body = k3m.join('body', [body, mouth] + L + Pt + S)
    body = finish(body, 9000)

    def shade(P, N):
        k = np.ones(len(P))
        isbud = (np.abs(P[:, 1] - 0.36) < 0.32) & (np.hypot(P[:, 0], P[:, 2]) < 0.3)
        k = np.where(isbud, 0.9 + 0.2 * np.clip((0.6 - P[:, 1]) / 0.5, 0, 1), k)
        t = np.stack([k, k, k], 1)
        top = P[:, 1] > 0.64
        r = np.hypot(P[:, 0], P[:, 2])
        pk = np.clip(r / 0.14, 0, 1)
        t[top, 0] *= 0.85 + 0.2 * pk[top]; t[top, 1] *= 0.6 + 0.45 * pk[top]; t[top, 2] *= 0.75 + 0.3 * pk[top]
        for s in (-1, 1):
            d = np.sqrt((P[:, 0] - s * 0.14) ** 2 + ((P[:, 1] - 0.34) * 1.2) ** 2)
            w = np.exp(-(d / 0.045) ** 2) * (P[:, 2] > 0.1) * isbud
            t[:, 0] *= 1 + 0.25 * w; t[:, 1] *= 1 - 0.12 * w
        return t
    paint(body, shade)
    eye = finish(eyes(0.0, 0.4, 0.235, 0.095, 0.068, 0x2E5A1A, ring=0x142A0A), 2400)
    arms = []
    lfa = gmat('leafarm', 0x58B840, Lay.SKIN, 0.6, 0.0, 0.0, Mode.SWAY, uv='sway', uvs=3.0, sway=(0.25, 0.4))
    for s in (-1, 1):
        px = s * 0.27
        st = curve_tube('stalk', [(px - s * 0.02, 0.37, 0), (px + s * 0.03, 0.355, 0.0)], 0.012, lfa, 8)
        bl = leaf('blade', lfa, 0.13, 0.055, (px + s * 0.02, 0.355, 0.0), s * math.pi / 2, 1.9, curl=0.2, thick=0.006)
        arms.append(finish(k3m.join('arm', [st, bl]), 800))
    feet = []
    for s in (-1, 1):
        px = s * 0.11
        f = blob('foot', [(px, 0.04, 0.03, 0.07, (1.2, 0.7, 1.4)), (px + s * 0.02, 0.025, 0.09, 0.03), (px - s * 0.025, 0.025, 0.08, 0.028)],
                 gmat('lfoot', 0x4AA834, Lay.SKIN, 0.6, uv='smooth', uvs=3.0), res=0.004)
        feet.append(finish(f, 700))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ Jelly: a cube of living jelly
def superquad(name, m, c, h, p=4.0, seg=64, rings=40):
    """A rounded cube |x/a|^p + |y/b|^p + |z/c|^p = 1 (game space)."""
    ob = k3m.sphere(name, 1.0, m, seg, rings)
    k3m.apply_all(ob)
    P = vco(ob)
    d = P / np.maximum(np.linalg.norm(P, axis=1, keepdims=True), 1e-9)
    s = (np.abs(d[:, 0] / h[0]) ** p + np.abs(d[:, 1] / h[1]) ** p + np.abs(d[:, 2] / h[2]) ** p) ** (-1.0 / p)
    Q = d * s[:, None] + np.array(c)
    set_co(ob, Q)
    return ob


def jelly():
    jm = gmat('jelly', 0x9BEA4C, Lay.SMOOTH, 0.1, 0.16, 0.0, Mode.CORE, uv='smooth', uvs=2.0)
    hl = gmat('shine', 0xEFFF9A, Lay.SMOOTH, 0.2, 0.9, 0.0, Mode.UNLIT)
    body = superquad('jelly', jm, (0, 0.33, 0), (0.3, 0.29, 0.27), p=3.6)
    def settle(P, N):
        t = np.clip((0.62 - P[:, 1]) / 0.6, 0, 1)
        Q = P.copy()
        k = 1 + 0.07 * t ** 3
        Q[:, 0] *= k; Q[:, 2] *= k
        Q += N * ((fbm3(P, 7, 5) - 0.5) * 0.01)[:, None]
        return Q
    deform(body, settle)
    drops = []
    for (x, z, r) in [(0.22, 0.24, 0.025), (-0.24, 0.2, 0.02)]:
        drops.append(blob('drip', [(x, 0.06, z, r), (x * 1.04, 0.03, z * 1.04, r * 0.8)], jm, res=0.004))
    shine = smooth_sphere('shine', 0.04, hl, (0.17, 0.555, 0.2), (1.3, 0.55, 0.6), 24, 12)
    shine2 = smooth_sphere('shine2', 0.018, hl, (0.215, 0.5, 0.235), (1, 1, 0.5), 16, 8)
    mouth = smile(0.0, 0.335, lambda x, y: (on_surface(body, x, y) or 0.27), 0.06, 0.022, 0.008, 0x1E4A10)
    body = finish(k3m.join('body', [body, shine, shine2, mouth] + drops), 6000)
    paint(body, lambda P, N: np.stack([np.ones(len(P)) * 0.95, 0.92 + 0.12 * np.clip((P[:, 1] - 0.05) / 0.55, 0, 1), np.ones(len(P)) * 0.9], 1))
    eye = finish(eyes(0.0, 0.42, 0.255, 0.105, 0.07, 0x2A5A1E, ring=0x123010), 2400)
    arms = []
    for s in (-1, 1):
        px = s * 0.3
        a = blob('arm', [(px, 0.32, 0.0, 0.04), (px + s * 0.04, 0.29, 0.01, 0.05)],
                 gmat('jarm', 0x8ADA3C, Lay.SMOOTH, 0.12, 0.15, 0.0, Mode.CORE, uv='smooth', uvs=2.0), res=0.004)
        arms.append(finish(a, 600))
    feet = []
    for s in (-1, 1):
        px = s * 0.13
        f = blob('foot', [(px, 0.035, 0.02, 0.065, (1.25, 0.62, 1.35))],
                 gmat('jfoot', 0x7ACA30, Lay.SMOOTH, 0.12, 0.12, 0.0, Mode.CORE, uv='smooth', uvs=2.0), res=0.004)
        feet.append(finish(f, 600))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ Fairy: a mushroom girl in a frilled dress
def ruffle(name, m, R, y, amp, n, w, thick=0.012, seg=160):
    """A ruffled band round the y axis: a ring strip that waves up and down."""
    bm = bmesh.new()
    rows = []
    for j in range(3):
        v = j / 2
        row = []
        for i in range(seg):
            a = 2 * math.pi * i / seg
            r = R + v * w
            yy = y - v * w * 0.4 + amp * math.sin(a * n) * v
            row.append(bm.verts.new(G(r * math.sin(a), yy, r * math.cos(a))))
        rows.append(row)
    for j in range(2):
        for i in range(seg):
            bm.faces.new((rows[j][i], rows[j][(i + 1) % seg], rows[j + 1][(i + 1) % seg], rows[j + 1][i]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = k3m.from_bm(name, bm, m)
    k3m.solidify(ob, thick)
    return ob


def fairy():
    dress = gmat('dress', 0x86D46A, Lay.SKIN, 0.65, uv='smooth', uvs=3.0)
    sash = gmat('sash', 0x4E9A3E, Lay.SKIN, 0.55, uv='smooth', uvs=3.0)
    lace = gmat('lace', 0xFFFFFF, Lay.SKIN, 0.7, uv='smooth', uvs=4.0)
    skin = gmat('fskin', 0xF4D6BE, Lay.SKIN, 0.6, uv='smooth', uvs=4.0)
    hair = gmat('hair', 0x6A3A2A, Lay.SKIN, 0.8, uv='smooth', uvs=4.0)
    hat = gmat('hat', 0xE04040, Lay.SKIN, 0.45, uv='smooth', uvs=3.0)
    dots = gmat('dots', 0xFFF8F0, Lay.SKIN, 0.5, 0.2, uv='smooth', uvs=3.0)
    hatu = gmat('hatunder', 0xF0E0C8, Lay.SKIN, 0.8)
    P = []
    # the dress: a fitted bodice over a bell skirt with soft folds and a wavy hem
    skirt = k3m.lathe('skirt', [(0.0, 0.165), (0.272, 0.165), (0.275, 0.2), (0.24, 0.27), (0.19, 0.34), (0.14, 0.4), (0.115, 0.44), (0.112, 0.48), (0.098, 0.51), (0.06, 0.528), (0.0, 0.532)], dress, 96)
    k3m.subsurf(skirt, 1)
    def folds(P, N):
        a = np.arctan2(P[:, 0], P[:, 2])
        t = np.clip((0.42 - P[:, 1]) / 0.25, 0, 1)
        k = 1 + 0.045 * t ** 1.5 * np.sin(a * 11 + 0.5) + 0.015 * t * np.sin(a * 23)
        Q = P.copy(); Q[:, 0] *= k; Q[:, 2] *= k
        Q[:, 1] += 0.008 * t * np.sin(a * 11 + 2.0) * (P[:, 1] < 0.2)
        return Q
    deform(skirt, folds)
    P.append(skirt)
    P.append(ruffle('petticoat', lace, 0.255, 0.18, 0.012, 26, 0.035, 0.008))
    P.append(k3m.torus('waist', 0.118, 0.016, sash, 48, 12, loc=G(0, 0.405, 0)))
    # a bow at the back
    for s in (-1, 1):
        lp = smooth_sphere('bowloop', 0.04, sash, (s * 0.045, 0.415, -0.13), (1.3, 0.75, 0.45), 24, 12)
        P.append(lp)
        P.append(curve_tube('bowtail', [(s * 0.01, 0.4, -0.125), (s * 0.03, 0.34, -0.15), (s * 0.05, 0.29, -0.16)], 0.012, sash, 8, radii=[0.012, 0.012, 0.006]))
    P.append(smooth_sphere('knot', 0.02, sash, (0, 0.408, -0.125), (1, 1, 0.8), 16, 8))
    # a petal collar
    for k in range(6):
        a = 2 * math.pi * k / 6 + math.pi / 6
        P.append(smooth_sphere('collar', 0.045, lace, (math.sin(a) * 0.075, 0.515, math.cos(a) * 0.075), (1.0, 0.3, 0.7), 20, 8))
    P.append(k3m.cylinder('neck', 0.034, 0.036, 0.07, skin, 24, loc=G(0, 0.56, 0)))
    head = smooth_sphere('head', 0.16, skin, (0, 0.66, 0), (1, 1, 1), 64, 40)
    k3m.apply_all(head)
    def face(P, N):
        Q = P.copy()
        y = (P[:, 1] - 0.66) / 0.16
        # a softer chin, fuller cheeks, a tiny nose
        Q[:, 0] *= 1 - 0.08 * np.clip(-y, 0, 1) ** 2
        Q[:, 2] += 0.01 * np.clip(-y, 0, 1) * (P[:, 2] > 0)
        nose = np.exp(-((P[:, 0] / 0.016) ** 2 + ((P[:, 1] - 0.645) / 0.018) ** 2)) * (P[:, 2] > 0.1)
        Q[:, 2] += 0.012 * nose
        return Q
    deform(head, face)
    P.append(head)
    hs = smooth_sphere('hair', 0.172, hair, (0, 0.672, -0.012), (1.04, 1.02, 1.0), 64, 40)
    k3m.apply_all(hs)
    # open the face: cut away the front below the fringe
    bm = bmesh.new(); bm.from_mesh(hs.data)
    kill = []
    for v in bm.verts:
        x, y, z = v.co.x, v.co.z, -v.co.y
        fringe = 0.705 - 0.045 * (abs(x) / 0.12) ** 2 + 0.008 * math.sin(x * 90)
        if z > 0.02 and y < fringe and abs(x) < 0.15:
            kill.append(v)
        elif z > 0.09 and y < fringe + 0.01:
            kill.append(v)
    bmesh.ops.delete(bm, geom=kill, context='VERTS')
    bm.to_mesh(hs.data); bm.free()
    k3m.solidify(hs, 0.014, 1.0)
    k3m.apply_all(hs)
    def strands(P, N):
        a = np.arctan2(P[:, 0], P[:, 2])
        d = 0.0035 * np.abs(np.sin(a * 22 + P[:, 1] * 8)) + 0.004 * (fbm3(P * np.array([1, 0.3, 1]), 18, 3) - 0.5)
        # the bob curls in at the ends
        tip = np.clip((0.6 - P[:, 1]) / 0.06, 0, 1)
        Q = P + N * d[:, None]
        Q[:, 0] *= 1 - 0.06 * tip; Q[:, 2] *= 1 - 0.04 * tip
        return Q
    deform(hs, strands)
    P.append(hs)
    # the mushroom hat at a jaunty angle, spotted, with gills under the brim
    hc = cap_mesh('hat', hat, [(0.245, 0.762), (0.255, 0.785), (0.24, 0.82), (0.2, 0.87), (0.14, 0.915), (0.07, 0.94), (0.0, 0.948)], 72, wave=0.01, nwave=6, bump=0.006, seed=5)
    hu = k3m.lathe('hatunder', [(0.0, 0.79), (0.12, 0.785), (0.245, 0.763)], hatu, 72, cap_top=False, cap_bottom=False)
    hg = gills('hatgills', hatu, 0.12, 0.24, 0.783, 0.765, 48, 0.012, 0.004)
    HD = [hc, hu, hg]
    for (a, t, sz) in [(0.0, 0.95, 0.032), (1.2, 0.55, 0.03), (2.5, 0.5, 0.028), (3.6, 0.6, 0.03), (4.8, 0.52, 0.027), (5.7, 0.35, 0.022), (0.6, 0.3, 0.024), (3.0, 0.25, 0.02)]:
        y = 0.79 + 0.15 * t
        rad = 0.25 * math.sqrt(max(0.0, 1 - ((y - 0.77) / 0.18) ** 2))
        x = rad * math.sin(a); z = rad * math.cos(a)
        n = Vector((x / 0.25, (y - 0.77) / 0.18, z / 0.25)).normalized()
        o = smooth_sphere('dot', sz, dots, (x, y, z), (1, 1, 1), 16, 8)
        rot = Vector(G(n.x, n.y, n.z)).to_track_quat('Z', 'Y').to_matrix().to_4x4()
        o.matrix_world = Matrix.Translation(o.location) @ rot @ Matrix.Diagonal((1.0, 1.0, 0.3, 1.0))
        HD.append(o)
    hatj = k3m.join('hatj', HD)
    hatj.matrix_world = Matrix.Translation(Vector(G(0, 0.77, 0))) @ Matrix.Rotation(math.radians(-9), 4, 'Y') @ Matrix.Rotation(math.radians(-6), 4, 'X') @ Matrix.Translation(-Vector(G(0, 0.77, 0)))
    P.append(hatj)
    mouth = smile(0.0, 0.612, lambda x, y: (on_surface(head, x, y) or 0.15), 0.018, 0.007, 0.0045, 0x8A3A3A)
    P.append(mouth)
    body = finish(k3m.join('body', P), 10000)

    def shade(P, N):
        t = np.ones((len(P), 3))
        for s in (-1, 1):
            d = np.sqrt((P[:, 0] - s * 0.088) ** 2 + ((P[:, 1] - 0.622) * 1.3) ** 2)
            w = np.exp(-(d / 0.03) ** 2) * (P[:, 2] > 0.08) * (np.abs(P[:, 1] - 0.66) < 0.16)
            t[:, 1] *= 1 - 0.3 * w; t[:, 2] *= 1 - 0.22 * w
        sk = (P[:, 1] < 0.45) & (P[:, 1] > 0.16)
        k = 0.88 + 0.16 * np.clip((P[:, 1] - 0.17) / 0.25, 0, 1)
        t[sk] *= k[sk][:, None]
        return t
    paint(body, shade)
    eye = finish(eyes(0.0, 0.67, 0.128, 0.058, 0.042, 0x5A3A1E, ring=0x2A1A0E, tall=1.2, lashes=0x2A1410), 2600)
    arms = []
    for s in (-1, 1):
        px = s * 0.13; py = 0.47
        A = [smooth_sphere('puff', 0.05, dress, (px + s * 0.01, py, 0), (1.05, 0.9, 1.05), 32, 16),
             ruffle('cuff', lace, 0.034, py - 0.035, 0.004, 10, 0.012, 0.004),
             curve_tube('arm', [(px + s * 0.02, py - 0.03, 0), (px + s * 0.025, py - 0.12, 0.005), (px + s * 0.02, py - 0.19, 0.01)], 0.026, skin, 16, radii=[0.028, 0.025, 0.023]),
             smooth_sphere('hand', 0.032, skin, (px + s * 0.02, py - 0.215, 0.012), (0.85, 1.1, 0.8), 24, 12),
             smooth_sphere('thumb', 0.012, skin, (px + s * 0.0, py - 0.205, 0.032), (1, 1.3, 1), 12, 6)]
        A[1].location = G(px + s * 0.02, 0.0, 0)
        arms.append(finish(k3m.join('arm', A), 1400))
    feet = []
    stock = gmat('stocking', 0xFFFFFF, Lay.SKIN, 0.7, uv='smooth', uvs=4.0)
    shoe = gmat('shoe', 0xB02A3A, Lay.SMOOTH, 0.3, uv='smooth', uvs=3.0)
    for s in (-1, 1):
        px = s * 0.07; py = 0.2
        F = [curve_tube('leg', [(px, py + 0.01, 0), (px, py - 0.09, 0.003), (px, py - 0.16, 0.006)], 0.03, stock, 16, radii=[0.032, 0.029, 0.026]),
             blob('shoe', [(px, 0.032, 0.03, 0.044, (1.0, 0.75, 1.55)), (px, 0.028, 0.07, 0.036, (1.05, 0.7, 1.0))], shoe, res=0.003),
             k3m.torus('strap', 0.031, 0.006, shoe, 24, 6, loc=G(px, 0.055, 0.02))]
        F[2].rotation_euler = (math.radians(15), 0, 0)
        feet.append(finish(k3m.join('foot', F), 1200))
    return [body, eye, arms[0], arms[1], feet[0], feet[1]]


# ------------------------------------------------------------------ rig: the pivots the game animates around
PIVOTS = {
    (0, 0): [(0, 0, 0), (0, 0.52, 0), (-0.32, 0.42, 0), (0.32, 0.42, 0), (-0.13, 0.12, 0), (0.13, 0.12, 0)],
    (0, 1): [(0, 0, 0), (0, 0.56, 0), (-0.28, 0.48, 0), (0.28, 0.48, 0), (-0.1, 0.14, 0), (0.1, 0.14, 0)],
    (0, 2): [(0, 0, 0), (0, 0.66, 0), (-0.28, 0.44, 0), (0.28, 0.44, 0), (-0.12, 0.17, 0), (0.12, 0.17, 0)],
    (0, 3): [(0, 0, 0), (0, 0.75, 0), (-0.22, 0.5, 0), (0.22, 0.5, 0), (-0.09, 0.22, 0), (0.09, 0.22, 0)],
    (1, 0): [(0, 0, 0), (0, 0.33, 0), (-0.23, 0.3, 0), (0.23, 0.3, 0), (-0.1, 0.1, 0), (0.1, 0.1, 0)],
    (1, 1): [(0, 0, 0), (0, 0.4, 0), (-0.27, 0.36, 0), (0.27, 0.36, 0), (-0.11, 0.1, 0), (0.11, 0.1, 0)],
    (1, 2): [(0, 0, 0), (0, 0.42, 0), (-0.3, 0.32, 0), (0.3, 0.32, 0), (-0.13, 0.07, 0), (0.13, 0.07, 0)],
    (1, 3): [(0, 0, 0), (0, 0.67, 0), (-0.13, 0.47, 0), (0.13, 0.47, 0), (-0.07, 0.2, 0), (0.07, 0.2, 0)],
}
BUILD = {(0, 0): ion, (0, 1): nova, (0, 2): volt, (0, 3): android, (1, 0): spore, (1, 1): liana, (1, 2): jelly, (1, 3): fairy}


def preview_materials():
    for m in bpy.data.materials:
        if 'rgb' not in m:
            continue
        try:
            m.use_nodes = True
        except Exception:
            pass
        nt = m.node_tree
        nt.nodes.clear()
        out = nt.nodes.new('ShaderNodeOutputMaterial')
        bs = nt.nodes.new('ShaderNodeBsdfPrincipled')
        rgb = m['rgb']
        col = (((rgb >> 16) & 255) / 255.0) ** 2.2, (((rgb >> 8) & 255) / 255.0) ** 2.2, ((rgb & 255) / 255.0) ** 2.2
        mix = nt.nodes.new('ShaderNodeMix'); mix.data_type = 'RGBA'; mix.blend_type = 'MULTIPLY'; mix.inputs['Factor'].default_value = 1.0
        mix.inputs['A'].default_value = (*col, 1)
        at = nt.nodes.new('ShaderNodeAttribute'); at.attribute_name = 'tint'
        nt.links.new(at.outputs['Color'], mix.inputs['B'])
        ao = nt.nodes.new('ShaderNodeAttribute'); ao.attribute_name = 'ao'
        mix2 = nt.nodes.new('ShaderNodeMix'); mix2.data_type = 'RGBA'; mix2.blend_type = 'MULTIPLY'; mix2.inputs['Factor'].default_value = 1.0
        nt.links.new(mix.outputs['Result'], mix2.inputs['A']); nt.links.new(ao.outputs['Color'], mix2.inputs['B'])
        nt.links.new(mix2.outputs['Result'], bs.inputs['Base Color'])
        bs.inputs['Roughness'].default_value = float(m['rough'])
        bs.inputs['Metallic'].default_value = float(m['metal'])
        if m['mode'] in (Mode.UNLIT, Mode.CORE):
            bs.inputs['Emission Color'].default_value = (*col, 1)
            bs.inputs['Emission Strength'].default_value = 1.5 if m['mode'] == Mode.UNLIT else 0.5
        nt.links.new(bs.outputs[0], out.inputs['Surface'])


def preview(objs, path, title=''):
    sc = bpy.context.scene
    # (an unpainted part is white in the game: give it a white tint here too)
    for ob in objs:
        if ob.type == 'MESH' and 'tint' not in ob.data.attributes:
            paint(ob, lambda P, N: np.ones((len(P), 3)))
    preview_materials()
    cam = bpy.data.cameras.new('cam'); cam.lens = 60
    co = bpy.data.objects.new('cam', cam); k3m.link(co)
    co.location = G(0.75, 0.75, 1.9)
    look = Vector(G(0, 0.45, 0))
    co.rotation_euler = (look - co.location).to_track_quat('-Z', 'Y').to_euler()
    sc.camera = co
    sun = bpy.data.lights.new('sun', 'SUN'); sun.energy = 3.0
    so = bpy.data.objects.new('sun', sun); k3m.link(so)
    so.rotation_euler = (math.radians(50), 0, math.radians(30))
    bg = next(n for n in sc.world.node_tree.nodes if n.bl_idname == 'ShaderNodeBackground')
    bg.inputs['Color'].default_value = (0.35, 0.4, 0.5, 1)
    sc.render.resolution_x = 520; sc.render.resolution_y = 520
    sc.cycles.samples = 24
    try:
        sc.cycles.use_denoising = True
    except Exception:
        pass
    sc.render.filepath = path
    bpy.ops.render.render(write_still=True)
    for o in (co, so):
        bpy.data.objects.remove(o, do_unlink=True)


def main(argv):
    out = 'core/src/main/resources/models/heroes.k3m'
    only = None; pdir = None
    i = 0
    rest = []
    while i < len(argv):
        if argv[i] == '--only':
            only = [tuple(int(x) for x in s.split('.')) for s in argv[i + 1].split(',')]; i += 2
        elif argv[i] == '--preview':
            pdir = argv[i + 1]; i += 2
        else:
            rest.append(argv[i]); i += 1
    if rest:
        out = rest[0]
    meshes = []
    for key in sorted(BUILD):
        if only and key not in only:
            continue
        k3m.reset()
        parts = BUILD[key]()
        k3m.bake_ao(parts, samples=64, dist=0.25)
        if pdir:
            os.makedirs(pdir, exist_ok=True)
            preview(parts, os.path.join(pdir, 'hero_%d_%d.png' % key))
        piv = PIVOTS[key]
        for p, ob in enumerate(parts):
            a = k3m.arrays(ob, piv[p])
            meshes.append(('%d.%d.%d' % (key[0], key[1], p), a, piv[p]))
        print('hero %d.%d: %s' % (key[0], key[1], k3m.stats(meshes[-6:])))
    if not only or out != 'core/src/main/resources/models/heroes.k3m':
        os.makedirs(os.path.dirname(out) or '.', exist_ok=True)
        k3m.write(out, meshes)
        print('wrote', out, k3m.stats(meshes))


if __name__ == '__main__':
    args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else sys.argv[1:]
    main(args)
