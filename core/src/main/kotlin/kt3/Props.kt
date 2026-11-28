package kt3

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A pre-rendered prop: image plus its placement in tiles relative to the object's anchor. */
class Sprite(val img: GImage, val left: Float, val top: Float, val w: Float, val h: Float) {
    fun draw(g: Gfx, x: Float, y: Float, alpha: Float = 1f) = g.drawImage(img, x + left, y + top, w, h, alpha)
}

/**
 * Level objects rendered like the characters: every prop is a small 2.5D
 * model of rounded boxes, capsules and ellipsoids with physically based
 * materials (painted and bare steel with chipped edges, grained wood,
 * brass, rubber, glass) — bevels, rivets, contact occlusion, specular
 * highlights and Fresnel — baked once per look and reused.
 */
object PropArt {
    private const val PPT = 128
    private val cache = HashMap<String, Sprite>()

    fun get(g: Gfx, key: String, ppt: Int = PPT, build: () -> List<Prim>): Sprite = cache.getOrPut(key) {
        val b = CharArt.bake(build(), ppt, 0x8C9AB0)
        Sprite(g.imageFromPixels(b.w, b.h, b.px), b.left, b.top, b.w / ppt.toFloat(), b.h / ppt.toFloat())
    }

    fun clear() = cache.clear()

    // ------------------------------------------------------------------ materials
    private fun n(x: Float, y: Float, s: Int) = Noise.value(x + 311f, y + 577f, 1 shl 14, s)
    private fun fbm(x: Float, y: Float, s: Int, o: Int = 3): Float { var a = 0f; var w = 0.5f; var f = 1f; var t = 0f; repeat(o) { a += n(x * f, y * f, s + it * 13) * w; t += w; w *= 0.5f; f *= 2.03f }; return a / t }
    private fun sm(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /** Industrial paint over steel: chipped where edges get knocked, grime low down, fine scratches. */
    fun paint(hex: Int, seed: Int, wear: Float = 1f, gloss: Float = 0.45f) = Mat { s, x, y, u, _, w ->
        s.set(hex)
        s.mul(0.9f + 0.14f * fbm(x * 18f, y * 18f, seed))
        val chip = fbm(x * 34f, y * 34f, seed + 5)
        val edge = 1f - sm(0.25f, 0.75f, w)
        val bare = sm(0.62f, 0.7f, chip * (0.6f + 0.8f * edge) * wear)
        s.mix(0xA8AEB6, bare)
        s.metal = 0.85f * bare; s.rough = gloss + (0.3f - gloss) * bare; s.spec = 0.7f + 0.3f * bare
        // grime gathers at the bottom and in the cavities
        s.mul(1f - 0.25f * sm(0.55f, 1f, u) * fbm(x * 6f, y * 6f, seed + 9) - 0.12f * edge * (1f - bare))
        val scr = abs(n(x * 3f + y * 40f, y * 2f, seed + 11) - 0.5f)
        if (scr < 0.01f) { s.mix(0xD8DCE2, (0.01f - scr) * 50f * wear * 0.6f) }
        s.bump = 0.0004f * fbm(x * 70f, y * 70f, seed + 3) - 0.0012f * bare
    }

    /** Bare machined steel, brushed along x. */
    fun steel(hex: Int = 0x9AA2AE, seed: Int = 7, rough: Float = 0.28f) = Mat { s, x, y, _, _, _ ->
        s.set(hex)
        s.mul(0.84f + 0.22f * fbm(x * 4f, y * 90f, seed) + 0.05f * fbm(x * 80f, y * 80f, seed + 1))
        s.metal = 0.95f; s.rough = rough; s.spec = 1f
        s.bump = 0.0003f * fbm(x * 6f, y * 160f, seed + 2)
    }

    /** Dark gunmetal with a blued tint (barrels, housings). */
    fun gunmetal(seed: Int = 21) = steel(0x4A525E, seed, 0.22f)

    /** Weathered planks: grain flowing along x, seams between planks, knots, darker end grain. */
    fun wood(hex: Int = 0x8A5A30, seed: Int = 31, planks: Float = 3f) = Mat { s, x, y, u, _, w ->
        s.set(hex)
        val p = floor(u * planks); val fv = u * planks - p
        val warp = fbm(x * 3f, y * 3f + p * 7f, seed + p.toInt()) * 2f
        val grain = 0.5f + 0.5f * sin((y * 40f + warp * 6f + p * 3.7f) * 3f + fbm(x * 9f, y * 2f, seed) * 8f)
        s.mul(0.72f + 0.22f * grain + 0.12f * (n(p, 3f, seed) - 0.5f))
        val seam = 1f - sm(0f, 0.08f, min(fv, 1f - fv))
        s.mul(1f - 0.55f * seam)
        val knot = fbm(x * 5f, y * 5f, seed + 4)
        if (knot > 0.72f) s.mix(0x3A2210, sm(0.72f, 0.8f, knot) * 0.7f)
        s.mul(0.85f + 0.15f * w)
        s.rough = 0.72f; s.spec = 0.35f
        s.bump = 0.0009f * grain - 0.0025f * seam + 0.0004f * fbm(x * 60f, y * 60f, seed + 2)
    }

    fun brass(seed: Int = 41) = Mat { s, x, y, _, _, _ ->
        s.set(0xD8A848); s.mul(0.82f + 0.24f * fbm(x * 30f, y * 30f, seed))
        val tarn = fbm(x * 12f, y * 12f, seed + 3); if (tarn > 0.62f) s.mix(0x5A4020, (tarn - 0.62f) * 2f)
        s.metal = 0.95f; s.rough = 0.22f; s.spec = 1f
    }

    fun rubber(hex: Int = 0x24262C, seed: Int = 51) = Mat { s, x, y, _, _, _ ->
        s.set(hex); s.mul(0.9f + 0.15f * fbm(x * 60f, y * 60f, seed)); s.rough = 0.8f; s.spec = 0.25f
        s.bump = 0.0004f * fbm(x * 120f, y * 120f, seed + 1)
    }

    /** Glossy coloured plastic / enamel (buttons, knobs, lenses when unlit). */
    fun gloss(hex: Int, seed: Int = 61) = Mat { s, x, y, _, _, _ -> s.set(hex); s.mul(0.95f + 0.08f * fbm(x * 40f, y * 40f, seed)); s.rough = 0.12f; s.spec = 1f; s.sss = 0.2f }

    /** A glowing lens or lamp: emissive core, hot white centre. */
    fun lamp(hex: Int, k: Float = 1f) = Mat { s, _, _, _, _, w -> s.set(hex); s.emit(hex, k * (0.5f + 0.5f * w)); s.emit(0xFFFFFF, max(0f, w - 0.6f) * 1.5f * k); s.rough = 0.08f; s.spec = 1f }

    /** Diamond tread plate. */
    fun tread(hex: Int = 0x7A828E, seed: Int = 71) = Mat { s, x, y, _, _, _ ->
        s.set(hex); s.mul(0.85f + 0.2f * fbm(x * 20f, y * 20f, seed))
        val a = (x * 9f + y * 9f) % 1f; val b = (x * 9f - y * 9f + 100f) % 1f
        val bumpA = sm(0.3f, 0.5f, a) * (1f - sm(0.5f, 0.7f, a)); val bumpB = sm(0.3f, 0.5f, b) * (1f - sm(0.5f, 0.7f, b))
        val d = if (((x * 9f).toInt() + (y * 9f).toInt()) % 2 == 0) bumpA * sm(0.2f, 0.4f, b) * (1f - sm(0.6f, 0.8f, b)) else bumpB * sm(0.2f, 0.4f, a) * (1f - sm(0.6f, 0.8f, a))
        s.bump = 0.0016f * d; s.mul(1f + 0.25f * d)
        s.metal = 0.9f; s.rough = 0.35f; s.spec = 1f
    }

    /** Yellow/black hazard stripes, worn. */
    fun hazard(seed: Int = 81) = Mat { s, x, y, _, _, w ->
        val st = ((x + y) * 5f % 1f + 1f) % 1f
        s.set(if (st < 0.5f) 0xE0B020 else 0x1C1C20)
        val wear = fbm(x * 30f, y * 30f, seed); if (wear > 0.66f) s.mix(0x8A8E96, (wear - 0.66f) * 2.5f)
        s.mul(0.8f + 0.2f * w); s.rough = 0.5f; s.spec = 0.5f
        s.bump = 0.0003f * fbm(x * 80f, y * 80f, seed + 1)
    }

    /** A top face seen from above: u 0 (far) .. 1 (near) darkens away from the viewer. */
    fun face(inner: Mat) = Mat { s, x, y, u, v, w ->
        inner.eval(s, x, y * 3f, u, v, w)
        s.mul(0.55f + 0.55f * u * u); if (u > 0.88f) s.mul(1f + (u - 0.88f) * 2f)
        s.bump *= 0.3f
    }

    /** Dark void (holes, slots). */
    val hole = Mat { s, _, _, _, _, _ -> s.set(0x08090C); s.rough = 0.9f; s.spec = 0.1f }

    private fun rivets(out: MutableList<Prim>, x0: Float, x1: Float, y: Float, step: Float, z: Float, r: Float = 0.026f) {
        var x = x0
        while (x <= x1 + 1e-3f) { out += ell(x, y, r, r, z, steel(0xB8BEC8, 9, 0.3f)); x += step }
    }

    // ------------------------------------------------------------------ props

    /** A moving platform w tiles wide and 0.5 tall: a painted steel girder with tread plate, hazard ends and rivets. */
    fun platform(g: Gfx, w: Int): Sprite = get(g, "plat$w") {
        val p = ArrayList<Prim>()
        val W = w.toFloat()
        p += box(W / 2, -TileBaker.FACE / 2 + 0.04f, W / 2 - 0.03f, TileBaker.FACE / 2, 0.02f, 0.01f, -0.01f, face(tread()), depth = 0.2f)
        p += box(W / 2, 0.27f, W / 2, 0.23f, 0.07f, 0.07f, 0f, paint(0x3E4652, 3))
        p += box(W / 2, 0.075f, W / 2 - 0.02f, 0.065f, 0.035f, 0.035f, 0.075f, tread())
        for (e in 0..1) p += box(if (e == 0) 0.13f else W - 0.13f, 0.3f, 0.1f, 0.15f, 0.03f, 0.03f, 0.075f, hazard(80 + e))
        rivets(p, 0.34f, W - 0.34f, 0.4f, 0.32f, 0.1f)
        // a channel lamp housing in the middle of every tile
        for (k in 0 until w) p += box(k + 0.5f, 0.27f, 0.13f, 0.06f, 0.04f, 0.03f, 0.075f, rubber())
        p
    }

    /** A wooden crate 0.96 tiles: planks, frame, diagonal brace, steel corners and nails. */
    fun crate(g: Gfx): Sprite = get(g, "crate") {
        val p = ArrayList<Prim>()
        val s = 0.48f
        p += box(s, -0.1f + 0.03f, s - 0.02f, 0.1f, 0.02f, 0.01f, -0.01f, face(wood(0xA87440, 30, 2f)), depth = 0.2f)
        p += box(s, s, s, s, 0.03f, 0.04f, 0f, wood(0x9A6838, 31, 3f))
        val fr = wood(0x7A4E26, 33, 1f)
        p += box(s, 0.075f, s, 0.07f, 0.02f, 0.03f, 0.03f, fr)
        p += box(s, 2 * s - 0.075f, s, 0.07f, 0.02f, 0.03f, 0.03f, fr)
        p += box(0.075f, s, 0.07f, s - 0.12f, 0.02f, 0.03f, 0.028f, fr)
        p += box(2 * s - 0.075f, s, 0.07f, s - 0.12f, 0.02f, 0.03f, 0.028f, fr)
        p += cap(0.16f, 0.8f, 0.8f, 0.16f, 0.05f, 0.05f, 0.026f, wood(0x845228, 35, 1f), depth = 0.5f)
        for ((cx, cy) in listOf(0.09f to 0.09f, 0.87f to 0.09f, 0.09f to 0.87f, 0.87f to 0.87f)) {
            p += box(cx, cy, 0.09f, 0.09f, 0.02f, 0.02f, 0.05f, paint(0x5A606A, 12, 1.4f, 0.35f))
            p += ell(cx, cy, 0.022f, 0.022f, 0.07f, steel(0xC0C6CE))
        }
        for (k in 0 until 6) { val x = 0.25f + k * 0.1f; p += ell(x, 0.075f, 0.012f, 0.012f, 0.06f, steel(0x6A6E76)); p += ell(x, 0.885f, 0.012f, 0.012f, 0.06f, steel(0x6A6E76)) }
        p
    }

    /** A heavy steel crate: needs both of you. Riveted frame, cross ribs, two painted figures. */
    fun heavyCrate(g: Gfx): Sprite = get(g, "heavy") {
        val p = ArrayList<Prim>()
        p += box(0.48f, -0.1f + 0.04f, 0.46f, 0.1f, 0.02f, 0.01f, -0.01f, face(tread(0x6A727E, 72)), depth = 0.2f)
        p += box(0.48f, 0.48f, 0.48f, 0.48f, 0.05f, 0.06f, 0f, paint(0x4A525C, 14, 0.8f, 0.38f))
        p += box(0.48f, 0.46f, 0.36f, 0.34f, 0.03f, 0.03f, 0.065f, paint(0x5A626C, 15, 0.6f, 0.4f), depth = 0.6f)
        p += box(0.48f, 0.87f, 0.4f, 0.05f, 0.02f, 0.03f, 0.07f, hazard(84))
        rivets(p, 0.1f, 0.86f, 0.06f, 0.152f, 0.1f, 0.022f)
        for (y in floatArrayOf(0.2f, 0.7f)) { p += ell(0.07f, y, 0.022f, 0.022f, 0.1f, steel(0xB8BEC8)); p += ell(0.89f, y, 0.022f, 0.022f, 0.1f, steel(0xB8BEC8)) }
        // the two of you, stencilled: it takes both to push
        p += ell(0.34f, 0.32f, 0.075f, 0.075f, 0.1f, gloss(0x3A8AF0)); p += box(0.34f, 0.53f, 0.1f, 0.1f, 0.05f, 0.03f, 0.1f, gloss(0x3A8AF0))
        p += ell(0.62f, 0.32f, 0.075f, 0.075f, 0.1f, gloss(0x5AD05A)); p += box(0.62f, 0.53f, 0.1f, 0.1f, 0.05f, 0.03f, 0.1f, gloss(0x5AD05A))
        p
    }

    /** Lever base (in the bottom of its cell): a cast housing with a slot. */
    fun leverBase(g: Gfx): Sprite = get(g, "leverBase") {
        listOf(
            box(0.5f, 0.9f, 0.34f, 0.1f, 0.06f, 0.06f, 0f, paint(0x50565E, 16, 1.2f)),
            box(0.5f, 0.83f, 0.2f, 0.025f, 0.02f, 0.01f, 0.05f, hole, depth = 0.3f),
            ell(0.5f, 0.85f, 0.06f, 0.06f, 0.06f, steel(0xA0A8B4)),
            ell(0.24f, 0.92f, 0.025f, 0.025f, 0.05f, steel(0xC0C6CE)), ell(0.76f, 0.92f, 0.025f, 0.025f, 0.05f, steel(0xC0C6CE)),
        )
    }

    /** Lever handle pointing up from its pivot at (0, 0), with a knob in the channel colour. */
    fun leverHandle(g: Gfx, color: Int): Sprite = get(g, "lever$color") {
        listOf(
            cap(0f, 0f, 0f, -0.5f, 0.045f, 0.035f, 0f, steel(0xB0B8C4, 17, 0.2f)),
            ell(0f, -0.56f, 0.11f, 0.11f, 0.02f, gloss(color and 0xFFFFFF)),
        )
    }

    /** Push button: a chrome bezel; the cap is a separate sprite so it can travel. */
    fun buttonBase(g: Gfx): Sprite = get(g, "buttonBase") {
        listOf(
            box(0.5f, 0.93f, 0.38f, 0.07f, 0.05f, 0.05f, 0f, paint(0x3A4048, 18)),
            box(0.5f, 0.87f, 0.3f, 0.03f, 0.03f, 0.02f, 0.03f, steel(0xC8CED8, 19, 0.15f)),
        )
    }
    fun buttonCap(g: Gfx, color: Int): Sprite = get(g, "button$color") {
        listOf(ell(0.5f, 0.8f, 0.24f, 0.13f, 0f, gloss(color and 0xFFFFFF)), ell(0.43f, 0.75f, 0.08f, 0.03f, 0.05f, Mat { s, _, _, _, _, w -> s.set(0xFFFFFF); s.alpha = 0.5f * w; s.rough = 0.05f }))
    }

    /** Pressure plate frame and its pad. */
    fun plateBase(g: Gfx, w: Int): Sprite = get(g, "plateBase$w") {
        listOf(box(w / 2f, 0.955f, w / 2f - 0.04f, 0.045f, 0.03f, 0.03f, 0f, paint(0x2C3038, 20)))
    }
    fun platePad(g: Gfx, w: Int, color: Int): Sprite = get(g, "plate$w$color") {
        val p = ArrayList<Prim>()
        p += box(w / 2f, 0.87f, w / 2f - 0.12f, 0.055f, 0.04f, 0.035f, 0f, gloss(color and 0xFFFFFF))
        p += box(w / 2f, 0.85f, w / 2f - 0.2f, 0.018f, 0.015f, 0.01f, 0.03f, tread(Col.darken(color, 0.2f) and 0xFFFFFF))
        p
    }

    /** Fan housing: a grille in a riveted steel frame. */
    fun fanHousing(g: Gfx): Sprite = get(g, "fan") {
        val p = ArrayList<Prim>()
        p += box(0.5f, 0.8f, 0.5f, 0.2f, 0.06f, 0.05f, 0f, paint(0x5A626E, 22))
        for (k in 0 until 7) p += box(0.14f + k * 0.12f, 0.76f, 0.035f, 0.08f, 0.02f, 0.015f, 0.06f, hole, depth = 0.4f)
        rivets(p, 0.08f, 0.92f, 0.93f, 0.21f, 0.07f, 0.02f)
        p
    }

    /** Laser receiver: an armoured socket with a crystal (lit or dark). */
    fun receiver(g: Gfx, color: Int, lit: Boolean): Sprite = get(g, "recv$color$lit") {
        val p = ArrayList<Prim>()
        p += box(0.5f, 0.5f, 0.42f, 0.42f, 0.1f, 0.08f, 0f, paint(0x4A505A, 24))
        p += ell(0.5f, 0.5f, 0.27f, 0.27f, 0.02f, steel(0xA8B0BC, 25, 0.2f))
        p += ell(0.5f, 0.5f, 0.2f, 0.2f, 0.04f, hole, depth = 0.2f)
        p += ell(0.5f, 0.5f, 0.15f, 0.21f, 0.05f, if (lit) lamp(color and 0xFFFFFF, 1.1f) else gloss(Col.darken(color, 0.55f) and 0xFFFFFF))
        for ((x, y) in listOf(0.16f to 0.16f, 0.84f to 0.16f, 0.16f to 0.84f, 0.84f to 0.84f)) p += ell(x, y, 0.03f, 0.03f, 0.06f, steel(0xC0C6CE))
        p
    }

    /** Laser emitter facing +x (rotated at draw time around the cell centre). */
    fun emitter(g: Gfx): Sprite = get(g, "emitter") {
        val p = ArrayList<Prim>()
        p += box(0.5f, 0.5f, 0.42f, 0.42f, 0.1f, 0.08f, 0f, paint(0x5A3A44, 26))
        for (k in 0 until 3) p += box(0.2f + k * 0.08f, 0.5f, 0.02f, 0.28f, 0.015f, 0.01f, 0.09f, hole, depth = 0.4f)
        p += cap(0.5f, 0.5f, 0.86f, 0.5f, 0.16f, 0.13f, 0.03f, gunmetal(27))
        p += ell(0.86f, 0.5f, 0.05f, 0.11f, 0.08f, steel(0xC8CED8, 28, 0.15f))
        p += ell(0.88f, 0.5f, 0.035f, 0.08f, 0.1f, lamp(0xFF3A3A, 1.2f))
        p += ell(0.16f, 0.16f, 0.03f, 0.03f, 0.1f, steel(0xC0C6CE)); p += ell(0.16f, 0.84f, 0.03f, 0.03f, 0.1f, steel(0xC0C6CE))
        p
    }

    /** A pressure mine: a dished steel body with prongs. */
    fun mine(g: Gfx): Sprite = get(g, "mine") {
        val p = ArrayList<Prim>()
        p += ell(0.5f, 0.95f, 0.36f, 0.06f, 0f, rubber(0x1C1E22))
        p += ell(0.5f, 0.86f, 0.3f, 0.12f, 0.02f, paint(0x4A4E3A, 28, 1.3f, 0.5f))
        p += ell(0.5f, 0.78f, 0.17f, 0.07f, 0.05f, steel(0x8A9096, 29, 0.3f))
        for (k in -1..1) p += cap(0.5f + k * 0.17f, 0.8f, 0.5f + k * 0.24f, 0.64f, 0.018f, 0.012f, 0.06f, steel(0xB0B6BE))
        p
    }

    /** A guard drone: an armoured sphere with a visor ring and thrusters (the eye is drawn live). */
    fun drone(g: Gfx): Sprite = get(g, "drone") {
        val p = ArrayList<Prim>()
        for (sd in floatArrayOf(-1f, 1f)) p += cap(0f, 0f, sd * 0.46f, 0.02f, 0.07f, 0.09f, -0.05f, gunmetal(31))
        p += ell(0f, 0f, 0.34f, 0.34f, 0f, paint(0x7A1E26, 32, 1.1f, 0.3f))
        p += ell(0f, 0f, 0.25f, 0.21f, 0.06f, steel(0x2A2E36, 33, 0.15f))
        for (k in 0 until 8) { val a = k * PI.toFloat() / 4f; p += ell(cos(a) * 0.3f, sin(a) * 0.3f, 0.022f, 0.022f, 0.08f, steel(0xC0C6CE)) }
        p
    }

    /** A riveted wall mount for guns (0.84 tiles square, centred). */
    fun gunMount(g: Gfx): Sprite = get(g, "mount") {
        val p = ArrayList<Prim>()
        p += box(0f, 0f, 0.43f, 0.43f, 0.09f, 0.07f, 0f, paint(0x464C56, 34, 1.2f))
        p += ell(0f, 0f, 0.27f, 0.27f, 0.03f, steel(0x6A727E, 35, 0.3f))
        for ((x, y) in listOf(-0.32f to -0.32f, 0.32f to -0.32f, -0.32f to 0.32f, 0.32f to 0.32f)) p += ell(x, y, 0.035f, 0.035f, 0.06f, steel(0xC0C6CE))
        p
    }

    /** A gun barrel along +x from the pivot (0, 0). */
    fun barrel(g: Gfx, len: Float, w: Float): Sprite = get(g, "barrel$len$w") {
        val p = ArrayList<Prim>()
        p += box(-0.05f, 0f, 0.2f, w * 1.4f, 0.06f, 0.05f, 0f, gunmetal(36))
        for (k in 0 until 3) p += box(-0.14f + k * 0.09f, 0f, 0.02f, w * 1.5f, 0.015f, 0.012f, 0.03f, steel(0x5A626E, 37, 0.3f))
        p += cap(0.05f, 0f, len - 0.06f, 0f, w / 2f, w / 2f * 0.88f, 0.02f, gunmetal(38))
        p += box(len - 0.06f, 0f, 0.06f, w * 0.62f, 0.02f, 0.03f, 0.05f, steel(0x8A929E, 39, 0.2f))
        p += ell(len - 0.01f, 0f, 0.02f, w * 0.3f, 0.09f, hole)
        p
    }

    /** The sentry's armoured head (a ball with a scope slot). */
    fun sentryHead(g: Gfx): Sprite = get(g, "sentry") {
        listOf(
            ell(0f, 0f, 0.31f, 0.31f, 0f, paint(0x3C424C, 40, 1f, 0.3f)),
            ell(0.08f, 0f, 0.2f, 0.09f, 0.3f, steel(0x1E2228, 41, 0.12f)),
        )
    }

    /** A rocket pod facing +x. */
    fun rocketPod(g: Gfx): Sprite = get(g, "pod") {
        val p = ArrayList<Prim>()
        p += box(0.19f, 0f, 0.39f, 0.24f, 0.08f, 0.07f, 0f, paint(0x4E5A3C, 42, 1.3f))
        p += box(0.02f, 0f, 0.035f, 0.22f, 0.01f, 0.02f, 0.08f, hazard(86))
        p += ell(0.58f, 0f, 0.06f, 0.18f, 0.05f, steel(0x6A727E, 43, 0.3f))
        p += ell(0.6f, 0f, 0.04f, 0.13f, 0.08f, hole)
        p
    }

    /** A brass key, lying along +x from its bow. */
    fun key(g: Gfx): Sprite = get(g, "key") {
        val p = ArrayList<Prim>()
        val b = brass()
        val n = 10
        for (k in 0 until n) { val a0 = k * 2 * PI.toFloat() / n; val a1 = (k + 1) * 2 * PI.toFloat() / n; p += cap(-0.16f + cos(a0) * 0.12f, sin(a0) * 0.12f, -0.16f + cos(a1) * 0.12f, sin(a1) * 0.12f, 0.035f, 0.035f, 0f, b) }
        p += cap(-0.02f, 0f, 0.32f, 0f, 0.035f, 0.035f, 0f, b)
        p += box(0.2f, 0.07f, 0.025f, 0.05f, 0.012f, 0.015f, 0f, b)
        p += box(0.29f, 0.06f, 0.025f, 0.04f, 0.012f, 0.015f, 0f, b)
        p
    }

    /** Checkpoint mast: a steel pole on a cast foot, with a lantern cage at the top. */
    fun mast(g: Gfx): Sprite = get(g, "mast") {
        val p = ArrayList<Prim>()
        p += cap(0f, -1.92f, 0f, 0f, 0.035f, 0.04f, 0f, steel(0xA0A8B4, 44, 0.25f))
        p += ell(0f, -0.02f, 0.17f, 0.06f, 0.02f, paint(0x30343C, 45))
        p += box(0f, -2.02f, 0.07f, 0.09f, 0.03f, 0.02f, 0.03f, Mat { s, _, _, _, _, _ -> s.set(0x2A2E34); s.alpha = 0.35f; s.rough = 0.1f; s.spec = 1f })
        for (sd in floatArrayOf(-1f, 1f)) p += cap(sd * 0.07f, -2.11f, sd * 0.07f, -1.93f, 0.012f, 0.012f, 0.05f, steel(0x3A3E46, 46, 0.3f))
        p += box(0f, -2.12f, 0.085f, 0.02f, 0.01f, 0.01f, 0.06f, steel(0x3A3E46))
        p
    }
}
