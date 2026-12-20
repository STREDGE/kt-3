package kt3

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One character in 3D: rigid parts that the renderer animates around their pivots. */
class CharModel(
    /** body (with head and fixed details), eyes, left arm, right arm, left leg, right leg. */
    val parts: Array<Mesh3>,
    /** Pivot of each part in the character's space (feet at y = 0, face towards +z). */
    val pivots: FloatArray,
    /** Light the character gives off (0xRRGGBB) and how strong. */
    val glow: Int, val glowK: Float,
    /** Jelly bodies wobble, robots do not bob. */
    val wobble: Float, val bob: Float,
)

/** Meshes of everything that moves, built once per GL context. */
class Models3(gl: Gl) {
    private val b = MeshBuilder()
    private fun done(gl: Gl): Mesh3 { val m = b.upload(gl); b.clear(); b.resetBounds(); return m }
    /** The traps and objects modelled in Blender (tools/blender/objects.py, same frames and sizes). */
    private val kit = Kit3.pack("objects")
    /** A model from the Blender pack when it has one, else the simpler one [f] builds here. */
    private inline fun model(name: String, gl: Gl, f: () -> Unit): Mesh3 {
        val k = kit?.get(name)
        if (k != null) b.kit(k) else f()
        return done(gl)
    }
    private val PIf = PI.toFloat()

    lateinit var saw: Mesh3
        private set
    lateinit var mace: Mesh3
        private set
    lateinit var rod: Mesh3
        private set
    lateinit var crate: Mesh3
        private set
    lateinit var heavy: Mesh3
        private set
    lateinit var leverBase: Mesh3
        private set
    lateinit var leverHandle: Mesh3
        private set
    lateinit var buttonBase: Mesh3
        private set
    lateinit var buttonCap: Mesh3
        private set
    lateinit var fanBlades: Mesh3
        private set
    lateinit var key: Mesh3
        private set
    lateinit var gem: Mesh3
        private set
    lateinit var drone: Mesh3
        private set
    lateinit var mine: Mesh3
        private set
    lateinit var mineWire: Mesh3
        private set
    lateinit var banner: Mesh3
        private set
    lateinit var faller: Mesh3
        private set
    lateinit var sentryHead: Mesh3
        private set
    lateinit var rocket: Mesh3
        private set
    lateinit var arm: Mesh3
        private set
    lateinit var coil: Mesh3
        private set
    lateinit var springPad: Mesh3
        private set
    lateinit var trapSpikes: Mesh3
        private set
    lateinit var crumble: Mesh3
        private set
    lateinit var lock: Mesh3
        private set
    lateinit var emitterHead: Mesh3
        private set
    lateinit var chainLink: Mesh3
        private set
    lateinit var shieldOrb: Mesh3
        private set
    val chars: Array<Array<CharModel>>

    init {
        // ---- a saw roller: five toothed blades on one axle across the band (spins about z)
        saw = model("saw", gl) {
            val n = 26
            val xs = FloatArray(n * 2); val ys = FloatArray(n * 2)
            for (k in 0 until n) {
                val a = 2 * PIf * k / n
                xs[k * 2] = cos(a) * 0.47f; ys[k * 2] = sin(a) * 0.47f
                val a2 = a + 2 * PIf / n * 0.8f
                xs[k * 2 + 1] = cos(a2) * 0.37f; ys[k * 2 + 1] = sin(a2) * 0.37f
            }
            b.color(0x2A2C32).mat(Lay.METAL, 0.35f, 0f, 1f)
            b.push().rotX(PIf / 2); b.cylinder(0.07f, 0.07f, -Z3.H + 0.2f, Z3.H - 0.2f, 10, false, false); b.pop()
            for ((i, z) in Z3.ROW5.withIndex()) {
                b.push().translate(0f, 0f, z).rotZ(i * 0.41f)
                b.color(0xD0D6DE).mat(Lay.METAL, 0.18f, 0f, 1f)
                b.extrude(xs, ys, n * 2, -0.03f, 0.03f)
                b.color(0x24262C).mat(Lay.METAL, 0.35f, 0f, 1f)
                b.push().rotX(PIf / 2); b.cylinder(0.13f, 0.13f, -0.07f, 0.07f, 14); b.pop()
                b.color(0xE0A020).mat(Lay.SMOOTH, 0.4f, 0.1f)
                b.push().rotX(PIf / 2); b.cylinder(0.05f, 0.05f, -0.075f, 0.075f, 8); b.pop()
                b.color(0x30343A).mat(Lay.METAL, 0.4f, 0f, 1f)
                for (k in 0 until 6) { val a = 2 * PIf * k / 6; b.push().translate(cos(a) * 0.24f, sin(a) * 0.24f, 0f).rotX(PIf / 2); b.cylinder(0.04f, 0.04f, -0.035f, 0.035f, 6); b.pop() }
                b.pop()
            }
        }
        // ---- the bob of a pendulum: a spiked iron log across the band
        mace = model("mace", gl) {
            val len = Z3.H - 0.3f
            b.color(0x3A3C44).mat(Lay.METAL, 0.35f, 0f, 1f)
            b.push().rotX(PIf / 2); b.cylinder(0.22f, 0.22f, -len, len, 14); b.pop()
            b.color(0x26282E).mat(Lay.METAL, 0.4f, 0f, 1f)
            for (z in floatArrayOf(-len, -len * 0.5f, 0f, len * 0.5f, len)) { b.push().translate(0f, 0f, z).rotX(PIf / 2); b.cylinder(0.25f, 0.25f, -0.07f, 0.07f, 14); b.pop() }
            b.color(0xB8BEC8).mat(Lay.METAL, 0.2f, 0f, 1f)
            val rings = 9
            for (r in 0 until rings) {
                val z = -len + 0.3f + (2 * len - 0.6f) * r / (rings - 1)
                for (k in 0 until 6) {
                    val a = 2 * PIf * k / 6 + r * 0.52f
                    b.push().translate(0f, 0f, z).rotZ(a)
                    b.cone(0.07f, 0.17f, 0.42f, 6)
                    b.pop()
                }
            }
        }
        // ---- the two rods a pendulum hangs on, from 0 down to -1 (scaled per pendulum)
        rod = model("rod", gl) {
            b.color(0x4A4C54).mat(Lay.METAL, 0.3f, 0f, 1f)
            for (z in floatArrayOf(-Z3.H + 0.5f, Z3.H - 0.5f)) { b.push().translate(0f, 0f, z); b.cylinder(0.045f, 0.045f, -1f, 0f, 6); b.pop() }
        }
        // ---- a row of crates strapped together across the band, and a long steel weight
        crate = model("crate", gl) {
            for (k in 0 until 8) {
                val z = -3.5f + k
                b.push().translate(0f, 0f, z).rotY((((k * 7) % 5) - 2) * 0.012f)
                b.color(if (k % 3 == 1) 0x9A6E44 else 0xA8784A).mat(Lay.WOOD, 0.75f)
                b.bevelBox(0f, 0f, 0f, 0.48f, 0.48f, 0.47f, 0.05f, 0.9f)
                b.color(0x5A4030).mat(Lay.WOOD, 0.8f)
                for (s in floatArrayOf(-1f, 1f)) { b.push().translate(s * 0.485f, 0f, 0f).rotX(if (k % 2 == 0) 0.785f else -0.785f); b.box(-0.012f, -0.05f, -0.6f, 0.012f, 0.05f, 0.6f); b.pop() }
                b.color(0x3A3C42).mat(Lay.METAL, 0.45f, 0f, 0.9f)
                for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) b.box(sx * 0.49f - 0.05f, sy * 0.49f - 0.05f, -0.49f, sx * 0.49f + 0.05f, sy * 0.49f + 0.05f, 0.49f)
                b.pop()
            }
            b.color(0x26282C).mat(Lay.METAL, 0.5f, 0f, 0.8f)
            for (y in floatArrayOf(-0.25f, 0.25f)) for (s in floatArrayOf(-1f, 1f)) b.box(s * 0.5f - 0.012f, y - 0.035f, -3.99f, s * 0.5f + 0.012f, y + 0.035f, 3.99f)
        }
        heavy = model("heavy", gl) {
            val hz = Z3.H - 0.12f
            b.color(0x5C6470).mat(Lay.METAL, 0.4f, 0f, 0.95f)
            b.bevelBox(0f, 0f, 0f, 0.48f, 0.48f, hz, 0.06f)
            b.color(0x464C56).mat(Lay.METAL, 0.45f, 0f, 0.95f)
            var z = -hz + 0.4f
            while (z < hz - 0.2f) { b.box(-0.5f, -0.5f, z - 0.06f, 0.5f, 0.5f, z + 0.06f); z += 0.9f }
            for (s in floatArrayOf(-1f, 1f)) {
                for (k in 0 until 9) {
                    b.color(if (k % 2 == 0) 0xE0B020 else 0x202226).mat(Lay.SMOOTH, 0.5f)
                    b.push().translate(s * 0.485f, -0.36f, -2f + k * 0.5f).rotX(0.6f); b.box(-0.012f, -0.08f, -0.17f, 0.012f, 0.08f, 0.17f); b.pop()
                }
                b.color(0xE0B020).mat(Lay.SMOOTH, 0.5f)
                b.box(s * 0.49f - 0.006f, 0.05f, -0.7f, s * 0.49f + 0.006f, 0.22f, 0.7f)
            }
        }
        // ---- lever
        leverBase = model("leverBase", gl) {
            b.color(0x3A3E46).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            b.bevelBox(0f, 0.11f, 0f, 0.24f, 0.11f, 0.28f, 0.06f)
            b.box(-0.3f, 0f, -0.32f, 0.3f, 0.04f, 0.32f)
            // the slot the handle swings in
            b.color(0x111216).mat(Lay.SMOOTH, 0.6f)
            b.box(-0.19f, 0.215f, -0.045f, 0.19f, 0.222f, 0.045f)
        }
        leverHandle = model("leverHandle", gl) {
            b.color(0x8A8E98).mat(Lay.METAL, 0.25f, 0f, 1f)
            b.cylinder(0.035f, 0.03f, 0f, 0.55f, 8)
            b.color(0xE03A3A).mat(Lay.SMOOTH, 0.3f, 0.05f)
            b.push().translate(0f, 0.58f, 0f); b.sphere(0.08f, 12, 8); b.pop()
        }
        // ---- button
        buttonBase = model("buttonBase", gl) {
            b.color(0x3A3E46).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            b.cylinder(0.36f, 0.34f, 0f, 0.08f, 18)
        }
        buttonCap = model("buttonCap", gl) {
            b.color(0xFFFFFF).mat(Lay.SMOOTH, 0.25f, 0.15f)
            b.cylinder(0.24f, 0.22f, 0f, 0.12f, 18)
        }
        // ---- fan blades (horizontal, spinning about Y)
        fanBlades = model("fanBlades", gl) {
            b.color(0x9AA0AA).mat(Lay.METAL, 0.3f, 0f, 1f)
            for (k in 0 until 5) { b.push().rotY(2 * PIf * k / 5).rotX(0.35f); b.box(0.05f, -0.015f, -0.07f, 0.42f, 0.015f, 0.07f); b.pop() }
            b.color(0x2A2C32); b.cylinder(0.08f, 0.08f, -0.04f, 0.05f, 10)
        }
        // ---- a golden key
        key = model("key", gl) {
            b.color(0xFFC43D).mat(Lay.METAL, 0.22f, 0.08f, 1f)
            b.push().translate(-0.16f, 0f, 0f).rotX(PIf / 2); b.torus(0.12f, 0.035f, 16, 8); b.pop()
            b.box(-0.04f, -0.03f, -0.025f, 0.3f, 0.03f, 0.025f)
            b.box(0.18f, -0.12f, -0.025f, 0.22f, -0.03f, 0.025f)
            b.box(0.25f, -0.09f, -0.025f, 0.29f, -0.03f, 0.025f)
        }
        // ---- a gem: a cut crystal that lights from inside (tinted per element)
        gem = model("gem", gl) {
            b.color(0xFFFFFF).mat(Lay.ICE, 0.1f, 0.3f, 0f, Mode.CORE)
            b.lathe(floatArrayOf(0f, -0.26f, 0.2f, 0.02f, 0.14f, 0.12f, 0f, 0.16f), 8)
        }
        // ---- a hunter drone: an armoured ball under four guarded rotors, one red eye forward (+x)
        drone = model("drone", gl) {
            b.color(0x4A4E58).mat(Lay.METAL, 0.3f, 0f, 1f)
            b.sphere(0.24f, 16, 10)
            // a dark belt round the middle and a sensor dome underneath
            b.color(0x202228).mat(Lay.METAL, 0.35f, 0f, 1f)
            b.torus(0.245f, 0.03f, 20, 5)
            b.push().translate(0f, -0.2f, 0f); b.sphere(0.09f, 10, 6); b.pop()
            for (k in 0 until 4) {
                val a = 2 * PIf * k / 4 + PIf / 4
                val ax = cos(a); val az = sin(a)
                b.color(0x2A2C32).mat(Lay.METAL, 0.35f, 0f, 1f)
                b.push().translate(ax * 0.27f, 0.12f, az * 0.27f).rotY(-a); b.box(-0.16f, -0.022f, -0.028f, 0.16f, 0.022f, 0.028f); b.pop()
                b.push().translate(ax * 0.43f, 0.14f, az * 0.43f); b.torus(0.14f, 0.017f, 16, 4); b.pop()
                b.push().translate(ax * 0.43f, 0.12f, az * 0.43f); b.cylinder(0.026f, 0.026f, -0.02f, 0.04f, 6); b.pop()
                b.color(0x9AA0AA).mat(Lay.METAL, 0.2f, 0f, 1f)
                b.push().translate(ax * 0.43f, 0.15f, az * 0.43f).rotY(a * 2.3f); b.box(-0.125f, -0.005f, -0.02f, 0.125f, 0.005f, 0.02f); b.pop()
            }
            b.color(0xFF3040).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT)
            b.push().translate(0.205f, 0.03f, 0f); b.sphere(0.07f, 10, 6); b.pop()
            // claws hanging under it
            b.color(0x9AA0AA).mat(Lay.METAL, 0.2f, 0f, 1f)
            for (k in 0 until 3) { val a = 2 * PIf * k / 3; b.push().translate(cos(a) * 0.13f, -0.15f, sin(a) * 0.13f).rotZ(PIf); b.cone(0.035f, 0f, 0.17f, 6); b.pop() }
        }
        // ---- one floor mine (in 3D a row of them lies across the band, with one gap)
        mine = model("mine", gl) {
            b.color(0x3A3C42).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            b.cylinder(0.3f, 0.28f, 0f, 0.07f, 16)
            b.color(0x55585E); b.push().translate(0f, 0.07f, 0f); b.lathe(floatArrayOf(0.2f, 0f, 0.17f, 0.08f, 0.08f, 0.14f, 0f, 0.15f), 12); b.pop()
            b.color(0xE0B020).mat(Lay.SMOOTH, 0.5f)
            b.push().translate(0f, 0.035f, 0f); b.torus(0.29f, 0.02f, 18, 4); b.pop()
            b.color(0x2A1414).mat(Lay.SMOOTH, 0.3f)
            b.push().translate(0f, 0.215f, 0f); b.sphere(0.045f, 8, 5); b.pop()
        }
        mineWire = model("mineWire", gl) {
            // the wire that links neighbouring mines (unit length along +z, scaled per span)
            b.color(0x2E3036).mat(Lay.METAL, 0.45f, 0f, 0.9f)
            b.box(-0.014f, 0f, 0f, 0.014f, 0.025f, 1f)
        }
        // ---- the banner of a checkpoint: cloth that ripples (uv.y = distance from the mast)
        banner = model("banner", gl) {
            b.color(0xFFFFFF).mat(Lay.SKIN, 0.85f, 0f, 0f, Mode.SWAY)
            val nx = 8; val ny = 3
            val base = b.verts
            for (j in 0..ny) for (i in 0..nx) {
                val u = i / nx.toFloat(); val v = j / ny.toFloat()
                b.vert(u * 0.62f, -v * (0.36f - u * 0.06f), 0f, 0f, 0f, 1f, u * 0.5f, u)
            }
            for (j in 0 until ny) for (i in 0 until nx) { val a = base + j * (nx + 1) + i; b.quad(a + nx + 1, a + nx + 2, a + 1, a); b.quad(a, a + 1, a + nx + 2, a + nx + 1) }
        }
        // ---- a rock shelf with stalactites under it that falls (top-left at the origin)
        faller = model("faller", gl) {
            b.color(0x7C7468).mat(Lay.ROCK, 0.9f)
            b.push().translate(0.5f, -0.1f, 0f); b.bevelBox(0f, 0f, 0f, 0.46f, 0.1f, Z3.H - 0.15f, 0.05f, 0.5f); b.pop()
            b.color(0x8C8478).mat(Lay.ROCK, 0.9f)
            for ((k, z) in Z3.ROW7.withIndex()) {
                val big = k % 2 == 1
                b.push().translate(0.5f + (if (big) 0f else 0.14f), -0.18f, z).rotX(PIf); b.cone(if (big) 0.26f else 0.17f, 0f, if (big) 0.78f else 0.5f, 7); b.pop()
                b.push().translate(0.28f, -0.18f, z + 0.3f).rotX(PIf); b.cone(0.09f, 0f, 0.32f, 6); b.pop()
            }
        }
        // ---- an aimed gun's head: it rides a rail across the band (along z) and turns about it; barrel along +x
        sentryHead = model("sentryHead", gl) {
            // the sleeve round the rail
            b.color(0x3A3E46).mat(Lay.METAL, 0.35f, 0f, 0.95f)
            b.push().rotX(PIf / 2); b.cylinder(0.19f, 0.19f, -0.32f, 0.32f, 16); b.pop()
            for (s in floatArrayOf(-1f, 1f)) { b.push().translate(0f, 0f, s * 0.3f).rotX(PIf / 2); b.cylinder(0.22f, 0.22f, -0.035f, 0.035f, 16); b.pop() }
            // the armoured head
            b.color(0x5A606A).mat(Lay.METAL, 0.3f, 0f, 0.95f)
            b.sphere(0.26f, 16, 10)
            b.color(0x2E3238).mat(Lay.METAL, 0.35f, 0f, 1f)
            b.push().rotZ(-PIf / 2); b.torus(0.2f, 0.035f, 18, 5); b.pop()
            // the barrel with a muzzle brake
            b.color(0x26282E).mat(Lay.METAL, 0.3f, 0f, 1f)
            b.push().rotZ(-PIf / 2); b.cylinder(0.085f, 0.072f, 0.16f, 0.66f, 12); b.translate(0f, 0.6f, 0f); b.cylinder(0.1f, 0.1f, 0f, 0.09f, 12); b.pop()
            // a sensor box over the barrel with the red eye
            b.color(0x34383F).mat(Lay.METAL, 0.35f, 0f, 0.9f)
            b.box(0.02f, 0.16f, -0.08f, 0.24f, 0.26f, 0.08f)
            b.color(0xFF3040).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT)
            b.push().translate(0.245f, 0.21f, 0f); b.sphere(0.04f, 8, 5); b.pop()
        }
        // ---- a homing rocket (nose along +x)
        rocket = model("rocket", gl) {
            b.color(0xE8E8EC).mat(Lay.METAL, 0.3f, 0f, 0.6f)
            b.push().rotZ(-PIf / 2); b.cylinder(0.1f, 0.1f, -0.3f, 0.18f, 12)
            b.color(0xD03030).mat(Lay.SMOOTH, 0.35f); b.translate(0f, 0.18f, 0f); b.cone(0.1f, 0f, 0.2f, 12)
            b.pop()
            b.color(0xD03030).mat(Lay.SMOOTH, 0.35f)
            b.push().rotZ(-PIf / 2); b.cylinder(0.103f, 0.103f, -0.06f, 0f, 12, false, false); b.pop()
            b.color(0x404248).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            for (k in 0 until 4) { b.push().rotX(PIf / 2 * k + PIf / 4); b.box(-0.32f, 0.07f, -0.012f, -0.16f, 0.2f, 0.012f); b.pop() }
            b.color(0x2A2A2E).mat(Lay.METAL, 0.45f, 0f, 1f)
            b.push().rotZ(-PIf / 2); b.cylinder(0.088f, 0.07f, -0.38f, -0.3f, 10, false, false); b.pop()
        }
        // ---- three unit arms along +x across the band (scaled per hazard)
        arm = model("arm", gl) {
            b.color(0x3E4048).mat(Lay.METAL, 0.35f, 0f, 1f)
            for (z in Z3.ROW3) b.box(0f, -0.06f, z - 0.07f, 1f, 0.06f, z + 0.07f)
        }
        // ---- a spring across the band: coils under one long pad
        coil = model("coil", gl) {
            val pts = FloatArray(41 * 3)
            for (k in 0..40) { val a = k / 40f * 5f * 2 * PIf; pts[k * 3] = cos(a) * 0.22f; pts[k * 3 + 1] = 0.04f + k / 40f * 0.34f; pts[k * 3 + 2] = sin(a) * 0.22f }
            b.color(0xC8CCD4).mat(Lay.METAL, 0.25f, 0f, 1f)
            for (z in Z3.ROW5) { b.push().translate(0f, 0f, z); b.tube(pts, 0.03f, 5); b.pop() }
            b.color(0x3A3E46); b.box(-0.36f, 0f, -Z3.H + 0.2f, 0.36f, 0.05f, Z3.H - 0.2f)
        }
        springPad = model("springPad", gl) {
            b.color(0xFF8A5D).mat(Lay.SMOOTH, 0.35f, 0.1f)
            b.bevelBox(0f, 0.035f, 0f, 0.42f, 0.035f, Z3.H - 0.15f, 0.02f)
            b.color(0xFFFFFF).mat(Lay.SMOOTH, 0.3f, 0.3f)
            for (z in Z3.ROW5) { b.push().translate(0f, 0.071f, z); b.disc(0.16f, 0f, 12, true); b.pop() }
        }
        // ---- pop-up spikes of a trap, across the band
        trapSpikes = model("trapSpikes", gl) {
            b.color(0x8A8E98).mat(Lay.METAL, 0.25f, 0f, 1f)
            for (iz in 0 until 9) for (ix in 0 until 3) { b.push().translate(-0.3f + ix * 0.3f, 0f, -3.6f + iz * 0.9f + (if (ix == 1) 0.45f else 0f) * (if (iz == 8) 0f else 1f)); b.cone(0.1f, 0f, 0.72f, 6); b.pop() }
            b.color(0x3A3C42); b.box(-0.45f, -0.05f, -Z3.H + 0.1f, 0.45f, 0f, Z3.H - 0.1f)
        }
        // ---- a crumbling block: sandstone with cracks, across the band
        crumble = model("crumble", gl) {
            b.color(0xB89A74).mat(Lay.BRICK, 0.9f)
            b.bevelBox(0f, 0f, 0f, 0.5f, 0.5f, Z3.H, 0.07f, 0.5f)
            b.color(0x5A4632).mat(Lay.SMOOTH, 0.9f)
            for (s in floatArrayOf(-1f, 1f)) for (k in 0 until 3) {
                val z = -2.6f + k * 2.6f
                b.push().translate(s * 0.502f, 0.05f, z).rotX(0.5f + k * 0.4f); b.box(-0.004f, -0.3f, -0.012f, 0.004f, 0.3f, 0.012f); b.pop()
                b.push().translate(s * 0.502f, -0.18f, z + 0.25f).rotX(-0.9f); b.box(-0.004f, -0.16f, -0.01f, 0.004f, 0.16f, 0.01f); b.pop()
            }
        }
        // ---- a lock block: brass across the band with a keyhole on every face you meet it from
        lock = model("lock", gl) {
            b.color(0xD8A840).mat(Lay.METAL, 0.3f, 0f, 1f)
            b.bevelBox(0f, 0f, 0f, 0.5f, 0.5f, Z3.H, 0.06f)
            b.color(0x9A7428).mat(Lay.METAL, 0.35f, 0f, 1f)
            for (z in floatArrayOf(-2.6f, 0f, 2.6f)) b.box(-0.51f, -0.51f, z - 0.08f, 0.51f, 0.51f, z + 0.08f)
            b.color(0x1A1410).mat(Lay.SMOOTH, 0.6f)
            for (s in floatArrayOf(-1f, 1f)) for (z in floatArrayOf(-1.3f, 1.3f)) {
                val xf = s * 0.503f
                b.push().translate(xf, 0.08f, z).rotZ(-s * PIf / 2); b.cylinder(0.08f, 0.08f, 0f, 0.004f, 12, false, true); b.pop()
                b.box(xf - 0.003f, -0.18f, z - 0.035f, xf + 0.003f, 0.06f, z + 0.035f)
            }
        }
        // ---- the turning emitter of a sweeping laser: a blade across the band with one lens slit
        //      along its whole length (the beam is a wall of light from edge to edge)
        emitterHead = model("emitterHead", gl) {
            val zw = Z3.ZW - 0.08f
            b.color(0x5A606A).mat(Lay.METAL, 0.3f, 0f, 1f)
            b.bevelBox(0.21f, 0f, 0f, 0.21f, 0.1f, zw, 0.03f)
            b.color(0x2A2D33).mat(Lay.METAL, 0.35f, 0f, 1f)
            for (k in -5..5) b.box(0.02f, -0.13f, k * 0.7f - 0.04f, 0.44f, 0.13f, k * 0.7f + 0.04f)
            b.color(0xFF3B5C).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT)
            b.box(0.42f, -0.04f, -zw + 0.06f, 0.435f, 0.04f, zw - 0.06f)
        }
        // ---- one link of the chain (long axis x, ring in the XY plane)
        chainLink = model("chainLink", gl) {
            b.color(0xB8BEC8).mat(Lay.METAL, 0.28f, 0f, 1f)
            b.push().scale(1.45f, 1f, 1f).rotX(PIf / 2); b.torus(0.065f, 0.022f, 12, 5); b.pop()
        }
        run {
            b.color(0xFFFFFF).mat(Lay.SMOOTH, 0.2f, 0f, 0f, Mode.CORE)
            b.sphere(1f, 18, 12)
            shieldOrb = done(gl)
        }
        chars = arrayOf(Array(Skins.COUNT) { buildChar(ION, it, gl) }, Array(Skins.COUNT) { buildChar(SPORE, it, gl) })
    }

    fun free(gl: Gl) {
        for (m in listOf(saw, mace, rod, crate, heavy, leverBase, leverHandle, buttonBase, buttonCap, fanBlades, key, gem, drone, mine, mineWire, banner, faller,
            sentryHead, rocket, arm, coil, springPad, trapSpikes, crumble, lock, emitterHead, chainLink, shieldOrb)) m.free(gl)
        for (team in chars) for (c in team) for (p in c.parts) p.free(gl)
    }

    // ================================================================ characters
    private fun eyes(x: Float, y: Float, z: Float, r: Float, iris: Int = 0x14202C) {
        for (s in floatArrayOf(-1f, 1f)) {
            b.color(0xF8F8F6).mat(Lay.SMOOTH, 0.2f)
            b.push().translate(s * x, y, z).scale(1f, 1.15f, 0.8f); b.sphere(r, 12, 8); b.pop()
            b.color(iris).mat(Lay.SMOOTH, 0.15f)
            b.push().translate(s * x, y - r * 0.05f, z + r * 0.62f).scale(1f, 1.2f, 0.6f); b.sphere(r * 0.55f, 10, 6); b.pop()
            b.color(0xFFFFFF).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT)
            b.push().translate(s * x + r * 0.2f, y + r * 0.3f, z + r * 0.95f); b.sphere(r * 0.17f, 6, 4); b.pop()
        }
    }

    private fun buildChar(who: Int, skin: Int, gl: Gl): CharModel {
        val parts = arrayOfNulls<Mesh3>(6)
        val pv = FloatArray(18)
        var glow = if (who == ION) 0x7FEBFF else 0xD8FF7A
        var glowK = 1f
        var wobble = 0f; var bob = 1f
        // the model made in Blender (tools/blender/heroes.py) when the pack has all six parts
        val kit = Kit3.pack("heroes")?.let { p -> (0 until 6).map { p["$who.$skin.$it"] }.takeIf { l -> l.all { it != null } } }
        fun part(i: Int, px: Float, py: Float, pz: Float, f: () -> Unit) {
            pv[i * 3] = px; pv[i * 3 + 1] = py; pv[i * 3 + 2] = pz
            b.clear(); b.resetBounds()
            val km = kit?.get(i)
            if (km != null) { b.kit(km); pv[i * 3] = km.pivot[0]; pv[i * 3 + 1] = km.pivot[1]; pv[i * 3 + 2] = km.pivot[2] } else f()
            parts[i] = b.upload(gl); b.clear(); b.resetBounds()
        }
        // limbs are built around their pivot; s = -1 left, +1 right
        when (who * 4 + skin) {
            0 -> { // Ion: a blob of living plasma with a glowing heart
                part(0, 0f, 0f, 0f) {
                    b.color(0x3FD8FF).mat(Lay.SMOOTH, 0.2f, 0.16f, 0f, Mode.CORE)
                    b.push().translate(0f, 0.44f, 0f).scale(1f, 1.12f, 0.92f); b.sphere(0.34f, 20, 14); b.pop()
                    // a crest of plasma
                    b.push().translate(0f, 0.8f, -0.02f).rotZ(0.3f); b.cone(0.09f, 0f, 0.16f, 8); b.pop()
                    b.push().translate(0.08f, 0.78f, 0f).rotZ(-0.5f); b.cone(0.06f, 0f, 0.11f, 8); b.pop()
                }
                part(1, 0f, 0.52f, 0f) { eyes(0.115f, 0f, 0.255f, 0.085f) }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.32f, 0.42f, 0f) { b.color(0x3FD8FF).mat(Lay.SMOOTH, 0.2f, 0.2f, 0f, Mode.CORE); b.push().translate(sg * 0.05f, -0.07f, 0.02f); b.sphere(0.075f, 10, 6); b.pop() }
                    part(4 + s, sg * 0.13f, 0.12f, 0f) { b.color(0x2AB0E8).mat(Lay.SMOOTH, 0.25f, 0.12f, 0f, Mode.CORE); b.push().translate(0f, -0.07f, 0.03f).scale(1.2f, 0.7f, 1.4f); b.sphere(0.085f, 10, 6); b.pop() }
                }
                glowK = 1.3f
            }
            1 -> { // Nova: a living quartz crystal
                part(0, 0f, 0f, 0f) {
                    b.color(0xF4DCFF).mat(Lay.ICE, 0.08f, 0.2f, 0f, Mode.CORE)
                    b.lathe(floatArrayOf(0f, 0.08f, 0.25f, 0.3f, 0.26f, 0.62f, 0f, 0.98f), 6)
                    b.color(0xD8B8FF)
                    b.push().translate(-0.18f, 0.62f, -0.06f).rotZ(0.4f); b.lathe(floatArrayOf(0.06f, 0f, 0.06f, 0.16f, 0f, 0.28f), 6); b.pop()
                    b.push().translate(0.2f, 0.58f, -0.08f).rotZ(-0.5f); b.lathe(floatArrayOf(0.05f, 0f, 0.05f, 0.12f, 0f, 0.22f), 6); b.pop()
                }
                part(1, 0f, 0.56f, 0f) { eyes(0.1f, 0f, 0.2f, 0.075f, 0x3A1A5A) }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.28f, 0.48f, 0f) { b.color(0xE8C8FF).mat(Lay.ICE, 0.1f, 0.2f, 0f, Mode.CORE); b.push().translate(sg * 0.04f, -0.02f, 0f).rotZ(PIf + sg * 0.3f); b.lathe(floatArrayOf(0.04f, 0f, 0.04f, 0.1f, 0f, 0.2f), 6); b.pop() }
                    part(4 + s, sg * 0.1f, 0.14f, 0f) { b.color(0xD8B8F0).mat(Lay.ICE, 0.1f, 0.15f, 0f, Mode.CORE); b.push().rotX(PIf); b.lathe(floatArrayOf(0.06f, 0f, 0.05f, 0.08f, 0f, 0.14f), 6); b.pop() }
                }
                glow = 0xE8C8FF
            }
            2 -> { // Volt: a small robot of polished metal
                part(0, 0f, 0f, 0f) {
                    b.color(0x9AA6B8).mat(Lay.METAL, 0.3f, 0f, 1f)
                    b.bevelBox(0f, 0.36f, 0f, 0.25f, 0.19f, 0.2f, 0.05f)
                    b.color(0xB8C2D0); b.push().translate(0f, 0.55f, 0f); b.lathe(floatArrayOf(0.22f, 0f, 0.22f, 0.08f, 0.16f, 0.2f, 0.0f, 0.25f), 16); b.pop()
                    b.color(0x1A1E26).mat(Lay.SMOOTH, 0.1f, 0f, 0.3f)
                    b.box(-0.17f, 0.6f, 0.17f, 0.17f, 0.72f, 0.2f)
                    b.color(0x6A7484).mat(Lay.METAL, 0.3f, 0f, 1f)
                    b.push().translate(0f, 0.8f, 0f); b.cylinder(0.012f, 0.012f, 0f, 0.13f, 5); b.pop()
                    b.color(0xFF4A3A).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT); b.push().translate(0f, 0.94f, 0f); b.sphere(0.03f, 8, 5); b.pop()
                    b.color(0xFFC43D).mat(Lay.SMOOTH, 0.3f, 0.6f, 0f, Mode.UNLIT); b.box(-0.06f, 0.3f, 0.2f, 0.06f, 0.4f, 0.205f)
                }
                part(1, 0f, 0.66f, 0f) {
                    b.color(0x6AF0FF).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT)
                    for (sg in floatArrayOf(-1f, 1f)) b.bevelBox(sg * 0.075f, 0f, 0.202f, 0.04f, 0.035f, 0.006f, 0.01f)
                }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.28f, 0.44f, 0f) {
                        b.color(0x6A7484).mat(Lay.METAL, 0.3f, 0f, 1f); b.push().translate(sg * 0.02f, 0f, 0f); b.cylinder(0.035f, 0.035f, -0.2f, 0f, 8); b.pop()
                        b.color(0x9AA6B8); b.push().translate(sg * 0.02f, -0.22f, 0f); b.sphere(0.05f, 8, 6); b.pop()
                    }
                    part(4 + s, sg * 0.12f, 0.17f, 0f) {
                        b.color(0x6A7484).mat(Lay.METAL, 0.3f, 0f, 1f); b.cylinder(0.045f, 0.045f, -0.13f, 0f, 8)
                        b.color(0x3A404A); b.box(-0.06f, -0.17f, -0.05f, 0.06f, -0.12f, 0.1f)
                    }
                }
                glow = 0x9AF8FF; glowK = 0.6f; bob = 0.4f
            }
            3 -> { // Android: a service android with hydraulics
                part(0, 0f, 0f, 0f) {
                    b.color(0xE2E6EC).mat(Lay.SMOOTH, 0.3f, 0f, 0.2f)
                    b.lathe(floatArrayOf(0.13f, 0.2f, 0.18f, 0.28f, 0.21f, 0.44f, 0.16f, 0.56f, 0f, 0.58f), 16)
                    b.color(0x6AF0FF).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT); b.push().translate(0f, 0.43f, 0.19f).rotX(PIf / 2); b.cylinder(0.045f, 0.045f, 0f, 0.02f, 10); b.pop()
                    b.color(0x5A606A).mat(Lay.METAL, 0.3f, 0f, 1f); b.push().translate(0f, 0.56f, 0f); b.cylinder(0.05f, 0.05f, 0f, 0.08f, 8); b.pop()
                    b.color(0xE2E6EC).mat(Lay.SMOOTH, 0.3f, 0f, 0.2f); b.push().translate(0f, 0.74f, 0f).scale(1f, 1.05f, 1f); b.sphere(0.15f, 16, 10); b.pop()
                    b.color(0x101418).mat(Lay.SMOOTH, 0.08f, 0f, 0.5f); b.push().translate(0f, 0.75f, 0.03f).scale(1.02f, 0.62f, 1f); b.sphere(0.135f, 14, 8); b.pop()
                }
                part(1, 0f, 0.75f, 0f) {
                    b.color(0x6AF0FF).mat(Lay.SMOOTH, 0.2f, 1f, 0f, Mode.UNLIT)
                    for (sg in floatArrayOf(-1f, 1f)) { b.push().translate(sg * 0.055f, 0f, 0.155f).scale(1.6f, 0.7f, 0.5f); b.sphere(0.022f, 8, 4); b.pop() }
                }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.22f, 0.5f, 0f) {
                        b.color(0x5A606A).mat(Lay.METAL, 0.3f, 0f, 1f); b.sphere(0.05f, 8, 6)
                        b.color(0xE2E6EC).mat(Lay.SMOOTH, 0.3f, 0f, 0.2f); b.cylinder(0.04f, 0.035f, -0.26f, -0.02f, 8)
                        b.color(0xC0A040).mat(Lay.METAL, 0.2f, 0f, 1f); b.push().translate(0f, 0f, -0.045f); b.cylinder(0.012f, 0.012f, -0.24f, -0.04f, 5); b.pop()
                    }
                    part(4 + s, sg * 0.09f, 0.22f, 0f) {
                        b.color(0xE2E6EC).mat(Lay.SMOOTH, 0.3f, 0f, 0.2f); b.cylinder(0.05f, 0.045f, -0.18f, 0f, 8)
                        b.color(0x3A404A).mat(Lay.METAL, 0.4f, 0f, 0.8f); b.box(-0.055f, -0.22f, -0.05f, 0.055f, -0.17f, 0.1f)
                    }
                }
                glow = 0x9AF8FF; glowK = 0.5f; bob = 0.5f
            }
            4 -> { // Spore: a real mushroom with glowing spots
                part(0, 0f, 0f, 0f) {
                    b.color(0xEDE6CC).mat(Lay.SKIN, 0.7f)
                    b.lathe(floatArrayOf(0f, 0.03f, 0.19f, 0.04f, 0.24f, 0.15f, 0.23f, 0.34f, 0.18f, 0.48f, 0f, 0.5f), 16)
                    b.color(0x8A8064).mat(Lay.SKIN, 0.85f)
                    b.push().translate(0f, 0.47f, 0f); b.disc(0.42f, 0f, 20, false); b.pop()
                    b.color(0x24907A).mat(Lay.SKIN, 0.45f)
                    b.lathe(floatArrayOf(0.43f, 0.47f, 0.45f, 0.52f, 0.4f, 0.63f, 0.3f, 0.75f, 0.16f, 0.84f, 0f, 0.87f), 20)
                    b.color(0xD8FF7A).mat(Lay.SMOOTH, 0.4f, 0.8f, 0f, Mode.UNLIT)
                    val spots = arrayOf(floatArrayOf(0f, 0.86f, 0f, 0.055f), floatArrayOf(0.25f, 0.76f, 0.12f, 0.045f), floatArrayOf(-0.22f, 0.76f, 0.17f, 0.05f), floatArrayOf(0.05f, 0.73f, 0.3f, 0.045f),
                        floatArrayOf(-0.3f, 0.66f, -0.12f, 0.04f), floatArrayOf(0.34f, 0.64f, -0.1f, 0.04f), floatArrayOf(0.1f, 0.78f, -0.24f, 0.045f), floatArrayOf(-0.12f, 0.6f, 0.36f, 0.035f), floatArrayOf(0.38f, 0.56f, 0.15f, 0.032f))
                    for (sp in spots) { b.push().translate(sp[0], sp[1], sp[2]); b.sphere(sp[3], 8, 5); b.pop() }
                }
                part(1, 0f, 0.33f, 0f) { eyes(0.085f, 0f, 0.19f, 0.065f, 0x1A2A14) }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.23f, 0.3f, 0f) { b.color(0xE4DCC0).mat(Lay.SKIN, 0.7f); b.push().translate(sg * 0.04f, -0.06f, 0f).scale(0.8f, 1.2f, 0.8f); b.sphere(0.06f, 8, 6); b.pop() }
                    part(4 + s, sg * 0.1f, 0.1f, 0f) { b.color(0xD8CEB0).mat(Lay.SKIN, 0.75f); b.push().translate(0f, -0.06f, 0.03f).scale(1.2f, 0.75f, 1.5f); b.sphere(0.075f, 8, 6); b.pop() }
                }
            }
            5 -> { // Liana: a plump bud with leaves and a flower
                part(0, 0f, 0f, 0f) {
                    b.color(0x6ACB4A).mat(Lay.SKIN, 0.55f)
                    b.push().translate(0f, 0.36f, 0f).scale(1f, 1.05f, 0.95f); b.sphere(0.28f, 18, 12); b.pop()
                    b.color(0x3E9A3A).mat(Lay.SKIN, 0.6f, 0f, 0f, Mode.SWAY)
                    for (k in 0 until 5) { b.push().translate(0f, 0.2f, 0f).rotY(2 * PIf * k / 5 + 0.3f).rotX(0.9f).translate(0f, 0.17f, 0f).scale(0.13f, 0.2f, 0.035f); b.sphere(1f, 8, 6); b.pop() }
                    b.color(0xFF8AD0).mat(Lay.SKIN, 0.5f, 0.12f)
                    for (k in 0 until 6) { b.push().translate(0f, 0.68f, 0f).rotY(2 * PIf * k / 6).rotX(-0.7f).translate(0f, 0f, 0.1f).scale(0.07f, 0.025f, 0.12f); b.sphere(1f, 8, 6); b.pop() }
                    b.color(0xFFE070).mat(Lay.SMOOTH, 0.4f, 0.5f, 0f, Mode.CORE); b.push().translate(0f, 0.7f, 0f); b.sphere(0.055f, 10, 6); b.pop()
                }
                part(1, 0f, 0.4f, 0f) { eyes(0.095f, 0f, 0.235f, 0.068f, 0x1A3014) }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.27f, 0.36f, 0f) { b.color(0x58B840).mat(Lay.SKIN, 0.6f, 0f, 0f, Mode.SWAY); b.push().translate(sg * 0.07f, -0.04f, 0f).rotZ(sg * 0.6f).scale(0.09f, 0.05f, 0.04f); b.sphere(1f, 8, 5); b.pop() }
                    part(4 + s, sg * 0.11f, 0.1f, 0f) { b.color(0x4AA834).mat(Lay.SKIN, 0.6f); b.push().translate(0f, -0.06f, 0.03f).scale(1.2f, 0.7f, 1.4f); b.sphere(0.07f, 8, 6); b.pop() }
                }
                glow = 0xFFB0E0; glowK = 0.7f
            }
            6 -> { // Jelly: a cube of living jelly
                part(0, 0f, 0f, 0f) {
                    b.color(0x9BEA4C).mat(Lay.SMOOTH, 0.1f, 0.16f, 0f, Mode.CORE)
                    b.bevelBox(0f, 0.33f, 0f, 0.3f, 0.29f, 0.27f, 0.11f)
                    b.color(0xEFFF9A).mat(Lay.SMOOTH, 0.2f, 0.9f, 0f, Mode.UNLIT)
                    b.push().translate(0.17f, 0.52f, 0.2f); b.sphere(0.03f, 6, 4); b.pop()
                }
                part(1, 0f, 0.42f, 0f) { eyes(0.105f, 0f, 0.255f, 0.07f, 0x14301A) }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.3f, 0.32f, 0f) { b.color(0x8ADA3C).mat(Lay.SMOOTH, 0.12f, 0.15f, 0f, Mode.CORE); b.push().translate(sg * 0.04f, -0.04f, 0f); b.sphere(0.06f, 8, 6); b.pop() }
                    part(4 + s, sg * 0.13f, 0.07f, 0f) { b.color(0x7ACA30).mat(Lay.SMOOTH, 0.12f, 0.12f, 0f, Mode.CORE); b.push().translate(0f, -0.03f, 0.02f).scale(1.2f, 0.7f, 1.3f); b.sphere(0.065f, 8, 6); b.pop() }
                }
                wobble = 1f; bob = 0.6f; glowK = 1.1f
            }
            else -> { // Fairy: a mushroom girl in a frilled dress
                part(0, 0f, 0f, 0f) {
                    b.color(0x86D46A).mat(Lay.SKIN, 0.65f)
                    b.lathe(floatArrayOf(0.27f, 0.17f, 0.25f, 0.24f, 0.16f, 0.4f, 0.11f, 0.5f, 0.0f, 0.53f), 18)
                    b.color(0xFFFFFF).mat(Lay.SKIN, 0.7f); b.push().translate(0f, 0.18f, 0f); b.torus(0.265f, 0.028f, 22, 6); b.pop()
                    b.color(0xF4D6BE).mat(Lay.SKIN, 0.6f)
                    b.push().translate(0f, 0.52f, 0f); b.cylinder(0.035f, 0.035f, 0f, 0.06f, 8, false, false); b.pop()
                    b.push().translate(0f, 0.66f, 0f); b.sphere(0.16f, 16, 12); b.pop()
                    b.color(0x6A3A2A).mat(Lay.SKIN, 0.8f); b.push().translate(0f, 0.67f, -0.03f).scale(1.05f, 1.02f, 1f); b.sphere(0.162f, 14, 10, 1f); b.pop()
                    b.color(0xE04040).mat(Lay.SKIN, 0.45f); b.push().translate(0f, 0.76f, 0f); b.lathe(floatArrayOf(0.25f, 0f, 0.24f, 0.05f, 0.18f, 0.13f, 0.09f, 0.18f, 0f, 0.19f), 18); b.pop()
                    b.color(0xFFF8F0).mat(Lay.SKIN, 0.5f, 0.2f)
                    for (sp in arrayOf(floatArrayOf(0f, 0.95f, 0f), floatArrayOf(0.15f, 0.86f, 0.1f), floatArrayOf(-0.13f, 0.87f, 0.12f), floatArrayOf(0.05f, 0.88f, -0.15f), floatArrayOf(-0.17f, 0.84f, -0.06f))) { b.push().translate(sp[0], sp[1], sp[2]); b.sphere(0.03f, 6, 4); b.pop() }
                    b.color(0xFF9A9A).mat(Lay.SKIN, 0.6f)
                    for (sg in floatArrayOf(-1f, 1f)) { b.push().translate(sg * 0.09f, 0.62f, 0.13f).scale(1f, 0.6f, 0.4f); b.sphere(0.03f, 6, 4); b.pop() }
                }
                part(1, 0f, 0.67f, 0f) { eyes(0.058f, 0f, 0.128f, 0.042f, 0x2A1A10) }
                for (s in 0..1) { val sg = if (s == 0) -1f else 1f
                    part(2 + s, sg * 0.13f, 0.47f, 0f) { b.color(0xF4D6BE).mat(Lay.SKIN, 0.6f); b.push().translate(sg * 0.02f, 0f, 0f); b.cylinder(0.03f, 0.026f, -0.2f, 0f, 6); b.pop(); b.push().translate(sg * 0.02f, -0.21f, 0f); b.sphere(0.035f, 6, 4); b.pop() }
                    part(4 + s, sg * 0.07f, 0.2f, 0f) {
                        b.color(0xF4D6BE).mat(Lay.SKIN, 0.6f); b.cylinder(0.032f, 0.03f, -0.17f, 0f, 6)
                        b.color(0xB02A3A).mat(Lay.SKIN, 0.4f); b.push().translate(0f, -0.18f, 0.03f).scale(1f, 0.7f, 1.5f); b.sphere(0.045f, 8, 5); b.pop()
                    }
                }
                glow = 0xFFC8D8; glowK = 0.5f
            }
        }
        @Suppress("UNCHECKED_CAST")
        return CharModel(parts as Array<Mesh3>, pv, glow, glowK, wobble, bob)
    }
}

/** Meshes that depend on the level: doors, platforms, plates, pendulum chains, the arms of turning saws. */
class LevelModels3(gl: Gl, level: Level) {
    private val b = MeshBuilder()
    val doors: Array<Mesh3>
    val platforms: Array<Mesh3>
    val plates: Array<Mesh3>
    val plateBases: Array<Mesh3>

    init {
        doors = Array(level.doors.size) { i ->
            val d = level.doors[i]
            val col = Pal.CHANNEL[(d.ch.coerceAtLeast(0)) % Pal.CHANNEL.size] and 0xFFFFFF
            b.clear(); b.resetBounds()
            // built with its top-left corner at the origin (x right, y down in map terms → -y)
            b.color(0x5A626E).mat(Lay.METAL, 0.35f, 0f, 0.95f)
            b.bevelBox(d.w / 2, -d.h / 2, 0f, d.w / 2 - 0.02f, d.h / 2, Z3.ZW, 0.06f)
            // glowing channel stripes on the faces you walk up to (and on the outer one)
            b.color(col).mat(Lay.SMOOTH, 0.3f, 0.55f, 0f, Mode.UNLIT)
            val zi = Z3.ZW - 0.2f
            if (d.h >= d.w) {
                var y = 0.35f
                while (y < d.h - 0.2f) {
                    b.box(0.12f, -y - 0.05f, Z3.ZW, d.w - 0.12f, -y + 0.05f, Z3.ZW + 0.012f)
                    b.box(0.006f, -y - 0.05f, -zi, 0.02f, -y + 0.05f, zi)
                    b.box(d.w - 0.02f, -y - 0.05f, -zi, d.w - 0.006f, -y + 0.05f, zi)
                    y += 0.7f
                }
                for (z in floatArrayOf(-zi, 0f, zi)) {
                    b.box(0.006f, -d.h + 0.15f, z - 0.04f, 0.02f, -0.15f, z + 0.04f)
                    b.box(d.w - 0.02f, -d.h + 0.15f, z - 0.04f, d.w - 0.006f, -0.15f, z + 0.04f)
                }
            } else {
                var x = 0.35f
                while (x < d.w - 0.2f) {
                    b.box(x - 0.05f, -d.h + 0.12f, Z3.ZW, x + 0.05f, -0.12f, Z3.ZW + 0.012f)
                    b.box(x - 0.05f, -0.002f, -zi, x + 0.05f, 0.01f, zi)
                    b.box(x - 0.05f, -d.h - 0.01f, -zi, x + 0.05f, -d.h + 0.002f, zi)
                    x += 0.7f
                }
            }
            b.color(0x30343C).mat(Lay.METAL, 0.4f, 0f, 0.9f)
            b.box(0.04f, -d.h, -Z3.ZW - 0.02f, d.w - 0.04f, -d.h + 0.1f, Z3.ZW + 0.02f)
            b.upload(gl)
        }
        platforms = Array(level.platforms.size) { i ->
            val p = level.platforms[i]
            b.clear(); b.resetBounds()
            b.color(0x6A7480).mat(Lay.METAL, 0.35f, 0f, 0.9f)
            b.bevelBox(p.w / 2, -0.25f, 0f, p.w / 2, 0.25f, Z3.ZW, 0.05f)
            b.color(0x9AA4B0).mat(Lay.GRATE, 0.5f, 0f, 0.8f)
            b.box(0.06f, -0.005f, -Z3.ZW + 0.06f, p.w - 0.06f, 0.012f, Z3.ZW - 0.06f, 0.5f)
            val col = if (p.ch >= 0) Pal.CHANNEL[p.ch % Pal.CHANNEL.size] and 0xFFFFFF else 0xFFC040
            b.color(col).mat(Lay.SMOOTH, 0.3f, 0.9f, 0f, Mode.UNLIT)
            var x = 0.3f
            while (x < p.w - 0.1f) { b.push().translate(x, -0.25f, Z3.ZW + 0.005f).rotX(PI.toFloat() / 2); b.cylinder(0.05f, 0.05f, 0f, 0.01f, 8, false, true); b.pop(); x += 0.6f }
            for (z in Z3.ROW5) for (e in 0..1) {
                val ex = if (e == 0) -0.004f else p.w + 0.004f
                b.push().translate(ex, -0.25f, z).rotZ(if (e == 0) PI.toFloat() / 2 else -PI.toFloat() / 2); b.cylinder(0.05f, 0.05f, -0.01f, 0f, 8, false, true); b.pop()
            }
            b.upload(gl)
        }
        plateBases = Array(level.plates.size) { i ->
            val p = level.plates[i]
            b.clear(); b.resetBounds()
            b.color(0x34383F).mat(Lay.METAL, 0.45f, 0f, 0.9f)
            b.box(0.02f, 0f, -Z3.ZW + 0.1f, p.w - 0.02f, 0.06f, Z3.ZW - 0.1f)
            b.upload(gl)
        }
        plates = Array(level.plates.size) { i ->
            val p = level.plates[i]
            val col = Pal.CHANNEL[(p.ch.coerceAtLeast(0)) % Pal.CHANNEL.size] and 0xFFFFFF
            b.clear(); b.resetBounds()
            b.color(0x8A929E).mat(Lay.METAL, 0.3f, 0f, 0.95f)
            b.bevelBox(p.w / 2, 0.05f, 0f, p.w / 2 - 0.08f, 0.05f, Z3.ZW - 0.16f, 0.025f)
            b.color(col).mat(Lay.SMOOTH, 0.3f, 0.8f, 0f, Mode.UNLIT)
            val ze = Z3.ZW - 0.2f
            b.box(0.12f, 0.1f, ze, p.w - 0.12f, 0.102f, ze + 0.04f)
            b.box(0.12f, 0.1f, -ze - 0.04f, p.w - 0.12f, 0.102f, -ze)
            b.box(0.12f, 0.1f, -ze, 0.16f, 0.102f, ze)
            b.box(p.w - 0.16f, 0.1f, -ze, p.w - 0.12f, 0.102f, ze)
            for (z in Z3.ROW5) b.box(p.w / 2 - 0.1f, 0.1f, z - 0.1f, p.w / 2 + 0.1f, 0.102f, z + 0.1f)
            b.upload(gl)
        }
    }

    fun free(gl: Gl) { for (m in doors + platforms + plates + plateBases) m.free(gl) }
}
