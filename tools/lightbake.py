"""
Bakes the light of one level with Blender Cycles (path tracing) into its light atlas.

    python tools/lightbake.py <scene.bin> <out.jpg> [samples]      (Blender as a Python module: pip install bpy)
    blender -b -P tools/lightbake.py -- <scene.bin> <out.jpg> [samples]

The scene comes from LmBakeTest (LMBAKE=... ./gradlew :core:test --tests kt3.LmBakeTest):
the level's static geometry with its light-atlas coordinates, albedo and glow per vertex, the
far landscape and the pools (they shade and glow, but get no atlas of their own), the lamps
and the world's sky, ground and sun.

What is baked: the sky with everything that hides it, the sun's light bounced off floors and
rock (not the sun itself: the game draws direct sunlight live, with sharp shadows), lamps and
glowing pools and crystals, all with soft shadows and colour bleeding. Intel Open Image Denoise
(its lightmap filter) cleans the result, which is stored as sqrt(irradiance / 4) in an RGB JPEG.
"""
import math
import sys
import time

import numpy as np
import bpy
import mathutils

EMAX = 4.0


def read_scene(path):
    data = open(path, 'rb').read()
    hdr = np.frombuffer(data, '<i4', 10)
    if hdr[0] != 0x4C4D5331:
        raise SystemExit('not a light scene: ' + path)
    aw, ah = int(hdr[1]), int(hdr[2])
    nbv, nbt, nov, nto, nl, nr = (int(x) for x in hdr[4:10])
    off = 40
    style = np.frombuffer(data, '<f4', 12, off); off += 48
    bv = np.frombuffer(data, '<f4', nbv * 14, off).reshape(nbv, 14); off += nbv * 56
    bt = np.frombuffer(data, '<i4', nbt * 3, off).reshape(nbt, 3); off += nbt * 12
    ov = np.frombuffer(data, '<f4', nov * 12, off).reshape(nov, 12); off += nov * 48
    ot = np.frombuffer(data, '<i4', nto * 3, off).reshape(nto, 3); off += nto * 12
    lights = np.frombuffer(data, '<f4', nl * 8, off).reshape(nl, 8); off += nl * 32
    rects = np.frombuffer(data, '<i4', nr * 4, off).reshape(nr, 4); off += nr * 16
    return dict(aw=aw, ah=ah, sky=style[0:3], ground=style[3:6], sun=style[6:9], sundir=style[9:12],
                bv=bv, bt=bt, ov=ov, ot=ot, lights=lights, rects=rects)


def to_blender(p):
    """Game coordinates (x right, y up, z towards the valley) to Blender's (z up)."""
    q = np.empty_like(p)
    q[:, 0] = p[:, 0]; q[:, 1] = -p[:, 2]; q[:, 2] = p[:, 1]
    return q


def make_mesh(name, pos, tris, alb, emi, uv=None):
    me = bpy.data.meshes.new(name)
    n = len(pos); nt = len(tris)
    me.vertices.add(n)
    me.vertices.foreach_set('co', to_blender(pos).astype(np.float32).ravel())
    me.loops.add(nt * 3)
    me.loops.foreach_set('vertex_index', tris.astype(np.int32).ravel())
    me.polygons.add(nt)
    me.polygons.foreach_set('loop_start', np.arange(0, nt * 3, 3, dtype=np.int32))
    try:
        me.polygons.foreach_set('loop_total', np.full(nt, 3, np.int32))
    except (AttributeError, TypeError, RuntimeError):
        pass  # derived from loop_start in newer versions
    me.update(calc_edges=True)
    try:
        me.shade_smooth()
    except AttributeError:
        me.polygons.foreach_set('use_smooth', np.ones(nt, bool))
    for nm, c in (('alb', alb), ('emi', emi)):
        a = me.attributes.new(nm, 'FLOAT_COLOR', 'POINT')
        rgba = np.ones((n, 4), np.float32); rgba[:, :3] = c
        a.data.foreach_set('color', rgba.ravel())
    if uv is not None:
        lay = me.uv_layers.new(name='lm')
        lay.data.foreach_set('uv', uv[tris.ravel()].astype(np.float32).ravel())
    ob = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(ob)
    return ob


def material(img):
    mat = bpy.data.materials.new('surface')
    mat.use_nodes = True
    nt = mat.node_tree; nodes = nt.nodes; nodes.clear()
    out = nodes.new('ShaderNodeOutputMaterial')
    dif = nodes.new('ShaderNodeBsdfDiffuse')
    em = nodes.new('ShaderNodeEmission'); em.inputs['Strength'].default_value = 1.0
    add = nodes.new('ShaderNodeAddShader')
    aa = nodes.new('ShaderNodeAttribute'); aa.attribute_name = 'alb'
    ae = nodes.new('ShaderNodeAttribute'); ae.attribute_name = 'emi'
    nt.links.new(aa.outputs['Color'], dif.inputs['Color'])
    nt.links.new(ae.outputs['Color'], em.inputs['Color'])
    nt.links.new(dif.outputs[0], add.inputs[0]); nt.links.new(em.outputs[0], add.inputs[1])
    nt.links.new(add.outputs[0], out.inputs['Surface'])
    tn = nodes.new('ShaderNodeTexImage'); tn.image = img
    nodes.active = tn
    return mat


def world(sky, ground):
    """Sky above, ground below, with a slope chosen so that the light falling on a floor (or a
    ceiling) under the open sky equals the game's hemisphere light there."""
    w = bpy.data.worlds.new('sky')
    bpy.context.scene.world = w
    w.use_nodes = True
    nt = w.node_tree; nodes = nt.nodes; nodes.clear()
    out = nodes.new('ShaderNodeOutputWorld')
    bg = nodes.new('ShaderNodeBackground'); bg.inputs['Strength'].default_value = 1.0
    tc = nodes.new('ShaderNodeTexCoord')
    sep = nodes.new('ShaderNodeSeparateXYZ')
    f = nodes.new('ShaderNodeMath'); f.operation = 'MULTIPLY_ADD'; f.use_clamp = False
    f.inputs[1].default_value = 0.75; f.inputs[2].default_value = 0.5
    mix = nodes.new('ShaderNodeVectorMath'); mix.operation = 'MULTIPLY_ADD'
    mix.inputs[0].default_value = tuple(float(s - g) for s, g in zip(sky, ground))
    mix.inputs[2].default_value = tuple(float(g) for g in ground)
    nt.links.new(tc.outputs['Generated'], sep.inputs[0])
    nt.links.new(sep.outputs['Z'], f.inputs[0])
    nt.links.new(f.outputs[0], mix.inputs[1])
    nt.links.new(mix.outputs[0], bg.inputs['Color'])
    nt.links.new(bg.outputs[0], out.inputs['Surface'])


def sun_light(col, d):
    """The sun lights only what the bake reaches after a bounce: its direct light is drawn live."""
    m = float(max(col.max(), 1e-4))
    ld = bpy.data.lights.new('sun', 'SUN')
    ld.color = tuple(float(c / m) for c in col)
    ld.energy = math.pi * m
    ld.angle = math.radians(1.5)
    ld.use_nodes = True
    nt = ld.node_tree
    emn = next(n for n in nt.nodes if n.bl_idname == 'ShaderNodeEmission')
    lp = nt.nodes.new('ShaderNodeLightPath')
    k = nt.nodes.new('ShaderNodeMath'); k.operation = 'MINIMUM'; k.inputs[1].default_value = 1.0
    nt.links.new(lp.outputs['Diffuse Depth'], k.inputs[0])
    nt.links.new(k.outputs[0], emn.inputs['Strength'])
    ob = bpy.data.objects.new('sun', ld)
    bpy.context.scene.collection.objects.link(ob)
    v = mathutils.Vector((float(d[0]), float(-d[2]), float(d[1]))).normalized()
    ob.rotation_euler = v.to_track_quat('Z', 'Y').to_euler()


def lamps(lights):
    for i, (x, y, z, r, g, b, rad, fl) in enumerate(lights):
        m = max(r, g, b, 1e-4)
        ld = bpy.data.lights.new('lamp%d' % i, 'POINT')
        ld.color = (float(r / m), float(g / m), float(b / m))
        ld.energy = float(45.0 * m)
        ld.shadow_soft_size = 0.2
        ob = bpy.data.objects.new('lamp%d' % i, ld)
        ob.location = (float(x), float(-z), float(y))
        bpy.context.scene.collection.objects.link(ob)


def denoise(rgb):
    try:
        import pyoidn
        return pyoidn.denoise(np.ascontiguousarray(rgb, dtype=np.float32), filter_type=pyoidn.OIDN_FILTER_TYPE_RT_LIGHTMAP)
    except Exception as e:  # no denoiser: a light blur instead
        print('denoise fallback:', e)
        k = np.array([1, 4, 6, 4, 1], np.float32); k /= k.sum()
        out = rgb.copy()
        for ax in (0, 1):
            out = sum(np.roll(out, i - 2, axis=ax) * k[i] for i in range(5))
        return out


def main(argv):
    src, dst = argv[0], argv[1]
    samples = int(argv[2]) if len(argv) > 2 else 64
    t0 = time.time()
    s = read_scene(src)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.render.engine = 'CYCLES'
    sc.cycles.device = 'CPU'
    sc.cycles.samples = samples
    sc.cycles.max_bounces = 4
    sc.cycles.diffuse_bounces = 3
    sc.cycles.glossy_bounces = 0
    sc.cycles.transmission_bounces = 0
    sc.cycles.transparent_max_bounces = 0
    sc.cycles.sample_clamp_indirect = 4.0
    aw, ah = s['aw'], s['ah']
    img = bpy.data.images.new('light', aw, ah, alpha=True, float_buffer=True)
    mat = material(img)
    bv, ov = s['bv'], s['ov']
    target = make_mesh('baked', bv[:, 0:3], s['bt'], bv[:, 8:11], bv[:, 11:14], uv=bv[:, 6:8])
    target.data.materials.append(mat)
    if len(ov):
        rest = make_mesh('rest', ov[:, 0:3], s['ot'], ov[:, 6:9], ov[:, 9:12])
        rest.data.materials.append(mat)
    world(s['sky'], s['ground'])
    sun_light(s['sun'], s['sundir'])
    lamps(s['lights'])
    for o in sc.objects:
        o.select_set(False)
    target.select_set(True)
    bpy.context.view_layer.objects.active = target
    b = sc.render.bake
    b.use_pass_direct = True; b.use_pass_indirect = True; b.use_pass_color = False
    b.margin = 2
    try:
        b.margin_type = 'EXTEND'
    except Exception:
        pass
    t1 = time.time()
    bpy.ops.object.bake(type='DIFFUSE')
    t2 = time.time()
    buf = np.empty(aw * ah * 4, np.float32)
    img.pixels.foreach_get(buf)
    rgb = buf.reshape(ah, aw, 4)[:, :, :3].copy()
    rgb = np.maximum(denoise(rgb), 0.0)
    # each chart's border ring repeats its edge, so filtering never reaches a neighbour
    for x0, y0, w, h in s['rects']:
        if w < 3 or h < 3:
            continue
        rgb[y0:y0 + h, x0] = rgb[y0:y0 + h, x0 + 1]
        rgb[y0:y0 + h, x0 + w - 1] = rgb[y0:y0 + h, x0 + w - 2]
        rgb[y0, x0:x0 + w] = rgb[y0 + 1, x0:x0 + w]
        rgb[y0 + h - 1, x0:x0 + w] = rgb[y0 + h - 2, x0:x0 + w]
    enc = (np.sqrt(np.clip(rgb / EMAX, 0.0, 1.0)) * 255.0 + 0.5).astype(np.uint8)
    from PIL import Image
    Image.fromarray(enc, 'RGB').save(dst, quality=90, subsampling=0, optimize=True)
    print('baked %s: %dx%d, %d+%d tris, %d lamps, %d samples: scene %.1fs, bake %.1fs, total %.1fs'
          % (dst, aw, ah, len(s['bt']), len(s['ot']), len(s['lights']), samples, t1 - t0, t2 - t1, time.time() - t0))


if __name__ == '__main__':
    args = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else sys.argv[1:]
    main(args)
