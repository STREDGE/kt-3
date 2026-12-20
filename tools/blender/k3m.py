"""
Shared Blender helpers for the game's models: building blocks, game materials, ambient
occlusion baked into vertex colours, and the K3M export the game loads (core Kit3.kt).

Run the model scripts with Blender as a Python module (/opt/bpyenv/bin/python tools/blender/heroes.py)
or with blender -b -P tools/blender/heroes.py.

Coordinates: models are built in Blender's space (z up, the front of a character faces -y) and
exported in the game's (x right, y up, z towards the camera): game = (x, z, -y).

K3M (little-endian):
    u32 magic 'K3M2', u32 mesh count, then per mesh:
    u16 name length, name (utf-8), f32 pivot[3], f32 bmin[3], f32 bmax[3], u32 vertices, u32 indices,
    vertices (26 bytes each): u16 x, y, z (in the box), i8 nx, ny, nz, pad, f32 u, v,
                              u8 r, g, b, ambient occlusion, u8 layer, roughness, glow, metal | mode << 4
    indices: u16 when there are at most 65535 vertices, else u32.
"""
import math
import struct

import numpy as np
import bpy
import bmesh
from mathutils import Matrix, Vector

MAGIC = 0x324D334B


class Lay:
    ROCK = 0; STRATA = 1; METAL = 2; WOOD = 3; ICE = 4; SMOOTH = 5; TILES = 6; BASALT = 7
    MOSS = 8; SKIN = 9; GRATE = 10; BRICK = 11; CLIFF = 12


class Mode:
    NORMAL = 0; CORE = 1; SWAY = 2; UNLIT = 3; SCROLL = 4; ICE = 5; CLIFF = 6; WATER = 7; LAVA = 8


# ------------------------------------------------------------------ scene
def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    _mats.clear()
    sc = bpy.context.scene
    sc.render.engine = 'CYCLES'
    sc.cycles.device = 'CPU'
    w = bpy.data.worlds.new('w')
    sc.world = w
    try:
        w.use_nodes = True
    except Exception:
        pass
    nt = w.node_tree
    bg = next((n for n in nt.nodes if n.bl_idname == 'ShaderNodeBackground'), None)
    if bg is None:
        bg = nt.nodes.new('ShaderNodeBackground')
        out = next((n for n in nt.nodes if n.bl_idname == 'ShaderNodeOutputWorld'), None) or nt.nodes.new('ShaderNodeOutputWorld')
        nt.links.new(bg.outputs[0], out.inputs['Surface'])
    bg.inputs['Color'].default_value = (1, 1, 1, 1)
    bg.inputs['Strength'].default_value = 1.0
    return sc


def link(ob):
    bpy.context.scene.collection.objects.link(ob)
    return ob


def remove(ob):
    me = ob.data if ob.type == 'MESH' else None
    bpy.data.objects.remove(ob, do_unlink=True)
    if me is not None and me.users == 0:
        bpy.data.meshes.remove(me)


# ------------------------------------------------------------------ materials
_mats = {}


def gmat(name, rgb, layer, rough=0.6, emis=0.0, metal=0.0, mode=Mode.NORMAL, uv='box', uvs=1.0, sway=(0.0, 1.0)):
    """A game material: tint 0xRRGGBB, texture layer, roughness, glow, metalness, shader mode,
    how texture coordinates are laid ('box', 'smooth', 'sway', 'cyl') and their tiling per unit."""
    key = (name, rgb, layer, rough, emis, metal, mode, uv, uvs, sway)
    if key in _mats:
        return _mats[key]
    m = bpy.data.materials.new(name)
    m['rgb'] = int(rgb); m['layer'] = int(layer); m['rough'] = float(rough); m['emis'] = float(emis)
    m['metal'] = float(metal); m['mode'] = int(mode); m['uv'] = uv; m['uvs'] = float(uvs)
    m['sway0'] = float(sway[0]); m['sway1'] = float(sway[1])
    r, g, b = ((rgb >> 16) & 255) / 255.0, ((rgb >> 8) & 255) / 255.0, (rgb & 255) / 255.0
    m.diffuse_color = (r ** 2.2, g ** 2.2, b ** 2.2, 1.0)
    _mats[key] = m
    return m


def set_mat(ob, m):
    ob.data.materials.clear()
    ob.data.materials.append(m)
    return ob


# ------------------------------------------------------------------ building blocks
def from_bm(name, bm, m=None, smooth=True):
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    ob = link(bpy.data.objects.new(name, me))
    if smooth:
        me.shade_smooth()
    if m is not None:
        set_mat(ob, m)
    return ob


def sphere(name, r=1.0, m=None, seg=32, rings=16, loc=(0, 0, 0), scale=(1, 1, 1)):
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=seg, v_segments=rings, radius=r)
    ob = from_bm(name, bm, m)
    ob.location = loc; ob.scale = scale
    return ob


def ico(name, r=1.0, m=None, sub=3, loc=(0, 0, 0), scale=(1, 1, 1)):
    bm = bmesh.new()
    bmesh.ops.create_icosphere(bm, subdivisions=sub, radius=r)
    ob = from_bm(name, bm, m)
    ob.location = loc; ob.scale = scale
    return ob


def cube(name, size=(1, 1, 1), m=None, loc=(0, 0, 0), smooth=False):
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    bmesh.ops.scale(bm, vec=Vector(size), verts=bm.verts)
    ob = from_bm(name, bm, m, smooth=smooth)
    ob.location = loc
    return ob


def cylinder(name, r1, r2, depth, m=None, seg=32, loc=(0, 0, 0), caps=True):
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=caps, cap_tris=False, segments=seg, radius1=r1, radius2=r2, depth=depth)
    ob = from_bm(name, bm, m)
    ob.location = loc
    return ob


def torus(name, R, r, m=None, seg=48, ring=16, loc=(0, 0, 0)):
    bm = bmesh.new()
    verts = []
    for i in range(seg):
        a = 2 * math.pi * i / seg
        for j in range(ring):
            b = 2 * math.pi * j / ring
            verts.append(bm.verts.new(((R + r * math.cos(b)) * math.cos(a), (R + r * math.cos(b)) * math.sin(a), r * math.sin(b))))
    for i in range(seg):
        for j in range(ring):
            a = verts[i * ring + j]; b = verts[((i + 1) % seg) * ring + j]
            c = verts[((i + 1) % seg) * ring + (j + 1) % ring]; d = verts[i * ring + (j + 1) % ring]
            bm.faces.new((a, b, c, d))
    ob = from_bm(name, bm, m)
    ob.location = loc
    return ob


def lathe(name, prof, m=None, seg=48, loc=(0, 0, 0), cap_top=True, cap_bottom=True):
    """Surface of revolution about z: prof = [(radius, z), ...] from bottom to top."""
    bm = bmesh.new()
    rings = []
    for (r, z) in prof:
        if r < 1e-6:
            rings.append([bm.verts.new((0, 0, z))])
        else:
            rings.append([bm.verts.new((r * math.cos(2 * math.pi * i / seg), r * math.sin(2 * math.pi * i / seg), z)) for i in range(seg)])
    for k in range(len(rings) - 1):
        a, b = rings[k], rings[k + 1]
        if len(a) == 1 and len(b) == 1:
            continue
        for i in range(seg):
            if len(a) == 1:
                bm.faces.new((a[0], b[i], b[(i + 1) % seg]))
            elif len(b) == 1:
                bm.faces.new((a[i], a[(i + 1) % seg], b[0]))
            else:
                bm.faces.new((a[i], a[(i + 1) % seg], b[(i + 1) % seg], b[i]))
    if cap_bottom and len(rings[0]) > 1:
        bm.faces.new(list(reversed(rings[0])))
    if cap_top and len(rings[-1]) > 1:
        bm.faces.new(rings[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    ob = from_bm(name, bm, m)
    ob.location = loc
    return ob


def tube(name, pts, r, m=None, seg=12, caps=True, radii=None):
    """A tube along a polyline of 3D points (Blender space); radii per point optional."""
    bm = bmesh.new()
    P = [Vector(p) for p in pts]
    n = len(P)
    rings = []
    prev_ax = None
    for k in range(n):
        t = (P[min(n - 1, k + 1)] - P[max(0, k - 1)]).normalized()
        h = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0))
        ax = t.cross(h).normalized() if prev_ax is None else (prev_ax - t * prev_ax.dot(t)).normalized()
        prev_ax = ax
        bx = t.cross(ax)
        rr = radii[k] if radii else r
        rings.append([bm.verts.new(P[k] + (ax * math.cos(2 * math.pi * s / seg) + bx * math.sin(2 * math.pi * s / seg)) * rr) for s in range(seg)])
    for k in range(n - 1):
        for s in range(seg):
            bm.faces.new((rings[k][s], rings[k][(s + 1) % seg], rings[k + 1][(s + 1) % seg], rings[k + 1][s]))
    if caps:
        bm.faces.new(list(reversed(rings[0])))
        bm.faces.new(rings[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    return from_bm(name, bm, m)


def metaballs(name, elems, m=None, res=0.02, thresh=0.6):
    """Blobs melted together: elems = [(x, y, z, radius[, 'BALL'|'ELLIPSOID', (sx, sy, sz)]), ...] -> a mesh."""
    mb = bpy.data.metaballs.new(name)
    mb.resolution = res
    mb.render_resolution = res
    mb.threshold = thresh
    for e in elems:
        el = mb.elements.new()
        el.co = e[:3]; el.radius = e[3]
        if len(e) > 4:
            el.type = e[4]
            if len(e) > 5:
                el.size_x, el.size_y, el.size_z = e[5]
        if len(e) > 6:
            el.stiffness = e[6]
    ob = link(bpy.data.objects.new(name + '_mb', mb))
    dg = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg))
    bpy.data.objects.remove(ob, do_unlink=True)
    bpy.data.metaballs.remove(mb)
    out = link(bpy.data.objects.new(name, me))
    me.shade_smooth()
    if m is not None:
        set_mat(out, m)
    return out


# ------------------------------------------------------------------ modifiers
def subsurf(ob, levels=2):
    md = ob.modifiers.new('ss', 'SUBSURF'); md.levels = levels; md.render_levels = levels
    return ob


def bevel(ob, width=0.02, segments=3, angle=40.0, profile=0.5):
    md = ob.modifiers.new('bv', 'BEVEL'); md.width = width; md.segments = segments
    md.limit_method = 'ANGLE'; md.angle_limit = math.radians(angle); md.profile = profile
    try:
        md.harden_normals = False
    except Exception:
        pass
    return ob


_tex_n = [0]


def displace(ob, kind='VORONOI', size=0.25, strength=0.02, mid=0.5, coords='LOCAL', direction='NORMAL', **kw):
    _tex_n[0] += 1
    t = bpy.data.textures.new('tx%d' % _tex_n[0], kind)
    if hasattr(t, 'noise_scale'):
        t.noise_scale = size
    for k, v in kw.items():
        setattr(t, k, v)
    md = ob.modifiers.new('ds', 'DISPLACE'); md.texture = t; md.strength = strength; md.mid_level = mid
    md.texture_coords = coords; md.direction = direction
    return ob


def solidify(ob, thick=0.01, offset=0.0):
    md = ob.modifiers.new('so', 'SOLIDIFY'); md.thickness = thick; md.offset = offset
    return ob


def boolean(ob, cutter, op='DIFFERENCE', hide=True):
    md = ob.modifiers.new('bo', 'BOOLEAN'); md.object = cutter; md.operation = op
    try:
        md.solver = 'EXACT'
    except Exception:
        pass
    if hide:
        cutter.hide_render = True
        cutter.hide_viewport = True
    return ob


def remesh(ob, voxel=0.01, adapt=0.0):
    md = ob.modifiers.new('rm', 'REMESH'); md.mode = 'VOXEL'; md.voxel_size = voxel; md.adaptivity = adapt
    return ob


def smooth(ob, factor=0.5, iters=5):
    md = ob.modifiers.new('sm', 'SMOOTH'); md.factor = factor; md.iterations = iters
    return ob


def decimate(ob, ratio=0.5):
    md = ob.modifiers.new('dc', 'DECIMATE'); md.ratio = ratio
    return ob


def apply_all(ob):
    """Bakes the transform and the modifier stack into the mesh."""
    dg = bpy.context.evaluated_depsgraph_get()
    me = bpy.data.meshes.new_from_object(ob.evaluated_get(dg))
    old = ob.data
    ob.modifiers.clear()
    ob.data = me
    if old.users == 0:
        bpy.data.meshes.remove(old)
    me.transform(ob.matrix_world)
    ob.matrix_world = Matrix.Identity(4)
    return ob


def join(name, objs):
    """Joins applied objects into one (materials kept per face)."""
    objs = [apply_all(o) for o in objs]
    bm = bmesh.new()
    mats = []
    for o in objs:
        me = o.data
        remap = []
        for mt in me.materials:
            if mt not in mats:
                mats.append(mt)
            remap.append(mats.index(mt))
        tmp = bmesh.new(); tmp.from_mesh(me)
        for f in tmp.faces:
            f.material_index = remap[f.material_index] if remap else 0
        me2 = bpy.data.meshes.new('tmp'); tmp.to_mesh(me2); tmp.free()
        bm.from_mesh(me2)
        bpy.data.meshes.remove(me2)
    for o in objs:
        remove(o)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me); bm.free()
    for mt in mats:
        me.materials.append(mt)
    ob = link(bpy.data.objects.new(name, me))
    return ob


def sharp(ob, angle=35.0):
    me = ob.data
    me.shade_smooth()
    try:
        me.set_sharp_from_angle(angle=math.radians(angle))
    except Exception:
        pass
    return ob


def tris(ob):
    ob.data.calc_loop_triangles()
    return len(ob.data.loop_triangles)


# ------------------------------------------------------------------ ambient occlusion into vertex colours
def bake_ao(objs, samples=48, dist=0.3):
    """Cycles ambient occlusion of every object against all the others, into its 'ao' corners."""
    sc = bpy.context.scene
    sc.cycles.samples = samples
    sc.world.light_settings.distance = dist
    for o in sc.objects:
        o.select_set(False)
    for o in objs:
        me = o.data
        if 'ao' in me.color_attributes:
            me.color_attributes.remove(me.color_attributes['ao'])
        ca = me.color_attributes.new('ao', 'BYTE_COLOR', 'CORNER')
        me.color_attributes.active_color = ca
        try:
            me.attributes.active_color = ca
        except Exception:
            pass
        if not me.materials:
            me.materials.append(gmat('plain', 0xFFFFFF, Lay.SMOOTH))
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    b = sc.render.bake
    b.target = 'VERTEX_COLORS'
    bpy.ops.object.bake(type='AO')


# ------------------------------------------------------------------ export
def _uv_box(p, fn, s):
    ax = np.argmax(np.abs(fn), axis=1)
    sg = np.sign(fn[np.arange(len(fn)), ax])
    u = np.where(ax == 2, sg * p[:, 0], np.where(ax == 0, -sg * p[:, 2], p[:, 0]))
    v = np.where(ax == 1, -sg * p[:, 2], p[:, 1])
    return np.stack([u, v], 1) * s


def _uv_smooth(p, n, s):
    up = np.abs(n[:, 1]) > 0.9
    t = np.cross(np.array([0.0, 1.0, 0.0]), n)
    tl = np.linalg.norm(t, axis=1, keepdims=True)
    t = np.where(up[:, None] | (tl < 1e-6), np.array([1.0, 0.0, 0.0]), t / np.maximum(tl, 1e-6))
    b = np.cross(n, t)
    return np.stack([np.sum(p * t, 1), np.sum(p * b, 1)], 1) * s


def arrays(ob, pivot=(0.0, 0.0, 0.0)):
    """Triangles of an applied mesh object as game-space vertex arrays (deduplicated)."""
    me = ob.data
    me.calc_loop_triangles()
    nt = len(me.loop_triangles)
    if nt == 0:
        return None
    tl = np.empty(nt * 3, np.int32); me.loop_triangles.foreach_get('loops', tl)
    tm = np.empty(nt, np.int32); me.loop_triangles.foreach_get('material_index', tm)
    tn = np.empty(nt * 3, np.float32); me.loop_triangles.foreach_get('normal', tn)
    nl = len(me.loops)
    lv = np.empty(nl, np.int32); me.loops.foreach_get('vertex_index', lv)
    co = np.empty(len(me.vertices) * 3, np.float32); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3)
    cn = np.empty(nl * 3, np.float32); me.corner_normals.foreach_get('vector', cn); cn = cn.reshape(-1, 3)
    mw = np.array(ob.matrix_world, np.float64)
    co = co @ mw[:3, :3].T + mw[:3, 3]
    nmat = np.linalg.inv(mw[:3, :3]).T
    cn = cn @ nmat.T
    tn = tn.reshape(-1, 3) @ nmat.T
    ao = np.ones(nl, np.float32)
    if 'ao' in me.color_attributes:
        ca = me.color_attributes['ao']
        buf = np.empty(len(ca.data) * 4, np.float32); ca.data.foreach_get('color', buf)
        buf = buf.reshape(-1, 4)[:, 0]
        ao = buf if ca.domain == 'CORNER' else buf[lv]
    tint = np.ones((nl, 3), np.float32)
    if 'tint' in me.color_attributes:
        ca = me.color_attributes['tint']
        buf = np.empty(len(ca.data) * 4, np.float32); ca.data.foreach_get('color', buf)
        buf = buf.reshape(-1, 4)[:, :3]
        tint = buf if ca.domain == 'CORNER' else buf[lv]
    mats = list(me.materials) or [gmat('plain', 0xFFFFFF, Lay.SMOOTH)]
    # per corner of every triangle, in the game's space
    pv = np.array(pivot, np.float64)

    def g(a):
        return np.stack([a[:, 0], a[:, 2], -a[:, 1]], 1)

    P = g(co[lv[tl]]) - pv
    N = g(cn[tl]); N /= np.maximum(np.linalg.norm(N, axis=1, keepdims=True), 1e-9)
    FN = g(np.repeat(tn, 3, axis=0)); FN /= np.maximum(np.linalg.norm(FN, axis=1, keepdims=True), 1e-9)
    M = np.repeat(tm, 3).clip(0, len(mats) - 1)
    UV = np.zeros((len(P), 2), np.float64)
    COL = np.zeros(len(P), np.uint32); MAT = np.zeros(len(P), np.uint32)
    A = ao[tl]; TI = tint[tl]
    for k, mt in enumerate(mats):
        sel = M == k
        if not sel.any():
            continue
        mode = mt.get('uv', 'box'); s = float(mt.get('uvs', 1.0))
        if mode == 'smooth':
            UV[sel] = _uv_smooth(P[sel], N[sel], s)
        elif mode == 'sway':
            y0, y1 = float(mt.get('sway0', 0.0)), float(mt.get('sway1', 1.0))
            UV[sel, 0] = P[sel, 0] * s
            UV[sel, 1] = np.clip((P[sel, 1] - y0) / max(y1 - y0, 1e-6), 0.0, 1.0)
        elif mode == 'swayx':
            # (a cloth hung from its left edge: u along it, the sway weight 0 at the mast, 1 at the free end)
            x0, x1 = float(mt.get('sway0', 0.0)), float(mt.get('sway1', 1.0))
            UV[sel, 1] = np.clip((P[sel, 0] - x0) / max(x1 - x0, 1e-6), 0.0, 1.0)
            UV[sel, 0] = UV[sel, 1] * 0.5 * s
        elif mode == 'cyl':
            ang = np.arctan2(P[sel, 0], P[sel, 2])
            UV[sel, 0] = ang / (2 * math.pi) * s * 4.0
            UV[sel, 1] = P[sel, 1] * s
        else:
            UV[sel] = _uv_box(P[sel], FN[sel], s)
        rgb = int(mt.get('rgb', 0xFFFFFF))
        base = np.array([(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255], np.float64)
        c = np.clip(np.round(base[None, :] * TI[sel]), 0, 255).astype(np.uint32)
        a = np.clip(np.round(A[sel] * 255.0), 0, 255).astype(np.uint32)
        COL[sel] = c[:, 0] | (c[:, 1] << 8) | (c[:, 2] << 16) | (a << 24)
        layer = int(mt.get('layer', Lay.SMOOTH)) & 255
        rough = int(round(float(mt.get('rough', 0.6)) * 255)) & 255
        emis = int(round(min(1.0, float(mt.get('emis', 0.0))) * 255)) & 255
        fl = (int(round(float(mt.get('metal', 0.0)) * 15)) & 15) | (int(mt.get('mode', 0)) << 4)
        MAT[sel] = np.uint32(layer | (rough << 8) | (emis << 16) | ((fl & 255) << 24))
    key = np.concatenate([np.round(P * 1e5), np.round(N * 512), np.round(UV * 1e4), COL[:, None].astype(np.float64), MAT[:, None].astype(np.float64)], 1)
    uniq, first, inv = np.unique(key, axis=0, return_index=True, return_inverse=True)
    return dict(pos=P[first], nrm=N[first], uv=UV[first], col=COL[first], mat=MAT[first], idx=inv.astype(np.uint32).ravel())


def write(path, meshes):
    """meshes: list of (name, arrays dict, pivot)."""
    with open(path, 'wb') as f:
        f.write(struct.pack('<II', MAGIC, len(meshes)))
        for name, a, pivot in meshes:
            nb = name.encode('utf-8')
            f.write(struct.pack('<H', len(nb))); f.write(nb)
            f.write(struct.pack('<3f', *[float(x) for x in pivot]))
            pos = a['pos']; nv = len(pos); ni = len(a['idx'])
            bmin = pos.min(0); bmax = pos.max(0); ext = np.maximum(bmax - bmin, 1e-6)
            f.write(struct.pack('<6f', *[float(x) for x in bmin], *[float(x) for x in bmax]))
            f.write(struct.pack('<II', nv, ni))
            rec = np.zeros(nv, dtype=[('p', '<u2', 3), ('n', 'i1', 4), ('uv', '<f4', 2), ('c', '<u4'), ('m', '<u4')])
            rec['p'] = np.clip(np.round((pos - bmin) / ext * 65535.0), 0, 65535).astype('<u2')
            nq = np.zeros((nv, 4), np.int8); nq[:, :3] = np.clip(np.round(a['nrm'] * 127.0), -127, 127).astype(np.int8)
            rec['n'] = nq
            rec['uv'] = a['uv'].astype('<f4')
            rec['c'] = a['col']; rec['m'] = a['mat']
            f.write(rec.tobytes())
            f.write(a['idx'].astype('<u2' if nv <= 65535 else '<u4').tobytes())


def stats(meshes):
    tv = sum(len(a['pos']) for _, a, _ in meshes); ti = sum(len(a['idx']) for _, a, _ in meshes) // 3
    return '%d meshes, %d verts, %d tris' % (len(meshes), tv, ti)
