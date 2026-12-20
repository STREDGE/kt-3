package kt3

import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * Prepares the light bake: for every level picked by LMBAKE ("all" or "0,3,9") it lays the
 * static geometry out in a light atlas, writes the layout the game reads (src/main/resources/lm)
 * and a scene for Blender (LMDUMP, default build/lmdump) that tools/lightbake.py bakes with Cycles.
 * Does nothing without LMBAKE.
 */
class LmBakeTest {
    private class Rect(val chunk: Int, val comp: Int, val w: Int, val h: Int, val shift: Int) { var x = 0; var y = 0 }

    @Test
    fun export() {
        val sel = System.getenv("LMBAKE") ?: return
        val dump = File(System.getenv("LMDUMP") ?: "build/lmdump").apply { mkdirs() }
        val res = File(System.getenv("LMRES") ?: "src/main/resources/lm").apply { mkdirs() }
        val ids = if (sel == "all") Levels.all.indices.toList() else sel.split(',').map { it.trim().toInt() }
        val tex = MatTex.get()
        val n = tex.size * tex.size
        val layMean = FloatArray(Lay.COUNT + 1) { l ->
            if (l >= Lay.COUNT) 0.5f else { var s = 0L; for (k in 0 until n) s += tex.albedo[(l * n + k) * 4].toInt() and 255; s / (n * 255f) }
        }
        for (i in ids) exportLevel(Levels.all[i], layMean, dump, res)
    }

    private fun f(b: Int) = Float.fromBits(b)

    private fun exportLevel(lv: Level, layMean: FloatArray, dump: File, res: File) {
        val t0 = System.nanoTime()
        val w3 = World3(lv, Diff.NORMAL)
        val nCh = w3.chunks.size
        val comps = Array(nCh) { LmCharts.components(w3.chunks[it]) }
        val pars = Array(nCh) { LmCharts.params(w3.chunks[it], comps[it]) }
        // ---- which pieces get a chart: big enough, and their material coordinates do not fold over
        var chartArea = 0.0
        val isChart = Array(nCh) { BooleanArray(comps[it].count) }
        var folded = 0; var foldedArea = 0.0
        for (c in 0 until nCh) for (k in 0 until comps[c].count) {
            val p = pars[c]
            if (p.area[k] < 1e-4f || p.uvArea[k] < 1e-9f || p.ku[k] <= 0f || p.kv[k] <= 0f) continue
            if (max(p.wM(k), p.hM(k)) < 0.16f) continue
            isChart[c][k] = true; chartArea += p.area[k]
        }
        var dens = sqrt(900_000.0 / max(chartArea, 1.0)).toFloat().coerceIn(3.5f, 10f)
        // folding: rasterise each chart at its own resolution and look for texels covered twice
        for (c in 0 until nCh) {
            val mb = w3.chunks[c]; val cp = comps[c]; val p = pars[c]
            val tris = trisOf(mb, cp)
            for (k in 0 until cp.count) {
                if (!isChart[c][k]) continue
                if (folds(mb, tris[k], p, k, dens)) { isChart[c][k] = false; folded++; foldedArea += p.area[k]; chartArea -= p.area[k] }
            }
        }
        // ---- pack
        var atlasW: Int; var atlasH: Int
        var rects: List<Rect>
        while (true) {
            atlasW = if (chartArea * dens * dens < 500_000) 1024 else 2048
            val list = ArrayList<Rect>()
            for (c in 0 until nCh) for (k in 0 until comps[c].count) {
                if (!isChart[c][k]) continue
                var shift = 0
                var tw: Int; var th: Int
                while (true) {
                    val sc = dens / (1 shl shift)
                    tw = ceil(pars[c].wM(k) * sc - 1e-3f).toInt().coerceAtLeast(1); th = ceil(pars[c].hM(k) * sc - 1e-3f).toInt().coerceAtLeast(1)
                    if ((tw + 2 <= atlasW && th + 2 <= 1024) || shift >= 3) break
                    shift++
                }
                list += Rect(c, k, tw + 2, th + 2, shift)
            }
            list.sortWith(compareByDescending<Rect> { it.h }.thenByDescending { it.w }.thenBy { it.chunk }.thenBy { it.comp })
            var x = 0; var y = 0; var shelf = 0
            for (r in list) {
                if (x + r.w > atlasW) { y += shelf; x = 0; shelf = 0 }
                r.x = x; r.y = y; x += r.w; shelf = max(shelf, r.h)
            }
            atlasH = (y + shelf + 7) / 8 * 8
            rects = list
            if (atlasH <= 2048) break
            dens *= 0.88f
        }
        val rectOf = HashMap<Long, Rect>()
        for (r in rects) rectOf[(r.chunk.toLong() shl 32) or r.comp.toLong()] = r
        // ---- atlas coordinates of every chart vertex (the game computes the same)
        val uv2 = Array(nCh) { c -> FloatArray(w3.chunks[c].verts * 2) { -1f } }
        for (c in 0 until nCh) {
            val mb = w3.chunks[c]; val cp = comps[c]; val p = pars[c]; val s = MeshBuilder.STRIDE
            for (vi in 0 until mb.verts) {
                val k = cp.of[vi]
                val r = rectOf[(c.toLong() shl 32) or k.toLong()] ?: continue
                val sc = dens / (1 shl r.shift)
                uv2[c][vi * 2] = r.x + 1f + (f(mb.v[vi * s + 6]) - p.uMin[k]) * p.ku[k] * sc
                uv2[c][vi * 2 + 1] = r.y + 1f + (f(mb.v[vi * s + 7]) - p.vMin[k]) * p.kv[k] * sc
            }
        }
        // ---- small pieces take the light of the nearest charted surface
        val grid = HashMap<Long, MutableList<Int>>() // packed (chunk, tri index)
        fun key(x: Int, y: Int, z: Int) = ((x + 4096).toLong() shl 40) or ((y + 4096).toLong() shl 20) or (z + 4096).toLong()
        for (c in 0 until nCh) {
            val mb = w3.chunks[c]; val cp = comps[c]; val s = MeshBuilder.STRIDE
            var t = 0
            while (t < mb.inn) {
                val i0 = mb.ix[t]
                if (isChart[c][cp.of[i0]]) {
                    var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var z0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; var z1 = -Float.MAX_VALUE
                    for (j in 0..2) { val o = mb.ix[t + j] * s; x0 = min(x0, f(mb.v[o])); x1 = max(x1, f(mb.v[o])); y0 = min(y0, f(mb.v[o + 1])); y1 = max(y1, f(mb.v[o + 1])); z0 = min(z0, f(mb.v[o + 2])); z1 = max(z1, f(mb.v[o + 2])) }
                    for (gz in floor(z0).toInt()..floor(z1).toInt()) for (gy in floor(y0).toInt()..floor(y1).toInt()) for (gx in floor(x0).toInt()..floor(x1).toInt())
                        grid.getOrPut(key(gx, gy, gz)) { ArrayList() } += (c shl 24) or (t / 3)
                }
                t += 3
            }
        }
        val words = Array(nCh) { c -> IntArray(comps[c].count * 2) }
        var proxies = 0; var lost = 0
        val cpt = FloatArray(3); val bary = FloatArray(3)
        for (c in 0 until nCh) {
            val mb = w3.chunks[c]; val cp = comps[c]; val s = MeshBuilder.STRIDE
            val cen = Array(cp.count) { DoubleArray(4) }
            for (vi in 0 until mb.verts) { val q = cen[cp.of[vi]]; q[0] += f(mb.v[vi * s]); q[1] += f(mb.v[vi * s + 1]); q[2] += f(mb.v[vi * s + 2]); q[3] += 1.0 }
            for (k in 0 until cp.count) {
                val r = rectOf[(c.toLong() shl 32) or k.toLong()]
                if (r != null) { words[c][k * 2] = r.x; words[c][k * 2 + 1] = r.y or (r.shift shl 12); continue }
                proxies++
                val q = cen[k]; val px = (q[0] / max(q[3], 1.0)).toFloat(); val py = (q[1] / max(q[3], 1.0)).toFloat(); val pz = (q[2] / max(q[3], 1.0)).toFloat()
                var best = Float.MAX_VALUE; var bu = 0f; var bv = 0f
                for (rad in intArrayOf(1, 3)) {
                    val gx = floor(px).toInt(); val gy = floor(py).toInt(); val gz = floor(pz).toInt()
                    for (dz in -rad..rad) for (dy in -rad..rad) for (dx in -rad..rad) {
                        val lst = grid[key(gx + dx, gy + dy, gz + dz)] ?: continue
                        for (e in lst) {
                            val hc = e ushr 24; val ti = (e and 0xFFFFFF) * 3
                            val hm = w3.chunks[hc]
                            val a = hm.ix[ti]; val b = hm.ix[ti + 1]; val cc = hm.ix[ti + 2]
                            val d2 = closest(hm, a, b, cc, px, py, pz, cpt, bary)
                            if (d2 < best) {
                                best = d2
                                bu = uv2[hc][a * 2] * bary[0] + uv2[hc][b * 2] * bary[1] + uv2[hc][cc * 2] * bary[2]
                                bv = uv2[hc][a * 2 + 1] * bary[0] + uv2[hc][b * 2 + 1] * bary[1] + uv2[hc][cc * 2 + 1] * bary[2]
                            }
                        }
                    }
                    if (best < Float.MAX_VALUE) break
                }
                if (best == Float.MAX_VALUE) { lost++; bu = 0.5f; bv = 0.5f }
                words[c][k * 2] = Lightmap.PROXY or floor(bu).toInt().coerceIn(0, atlasW - 1)
                words[c][k * 2 + 1] = floor(bv).toInt().coerceIn(0, atlasH - 1)
            }
        }
        // ---- the layout the game reads
        File(res, "L%02d.lay".format(lv.index)).outputStream().buffered().use { os ->
            val o = DataOutputStream(os)
            o.writeInt(Lightmap.MAGIC); o.writeShort(atlasW); o.writeShort(atlasH); o.writeFloat(dens)
            o.writeInt(nCh)
            for (c in 0 until nCh) { o.writeInt(w3.chunks[c].verts); o.writeInt(comps[c].count) }
            for (c in 0 until nCh) for (k in 0 until comps[c].count) { o.writeShort(words[c][k * 2]); o.writeShort(words[c][k * 2 + 1]) }
        }
        // ---- the scene for Blender
        writeScene(File(dump, "L%02d.bin".format(lv.index)), w3, comps, isChart, uv2, atlasW, atlasH, dens, rects, layMean)
        val used = rects.sumOf { it.w * it.h }
        println("LM level ${lv.index} ${lv.name}: atlas ${atlasW}x$atlasH, %.1f texels/m, charts ${rects.size}, proxies $proxies (lost $lost), folded $folded (%.1f m2), fill %.0f%%, %.1f s"
            .format(dens, foldedArea, 100.0 * used / (atlasW * atlasH), (System.nanoTime() - t0) / 1e9))
    }

    private fun trisOf(mb: MeshBuilder, cp: LmCharts.Comps): Array<IntArray> {
        val cnt = IntArray(cp.count)
        var t = 0
        while (t < mb.inn) { cnt[cp.of[mb.ix[t]]]++; t += 3 }
        val out = Array(cp.count) { IntArray(cnt[it]) }
        val fill = IntArray(cp.count)
        t = 0
        while (t < mb.inn) { val k = cp.of[mb.ix[t]]; out[k][fill[k]++] = t; t += 3 }
        return out
    }

    /** True when more than a few texels of the chart are covered by two triangles. */
    private fun folds(mb: MeshBuilder, tris: IntArray, p: LmCharts.Params, k: Int, dens: Float): Boolean {
        val s = MeshBuilder.STRIDE
        val tw = ceil(p.wM(k) * dens).toInt().coerceIn(1, 4096); val th = ceil(p.hM(k) * dens).toInt().coerceIn(1, 4096)
        if (tw.toLong() * th > 4_000_000L) return false
        val cov = ByteArray(tw * th)
        val xs = FloatArray(3); val ys = FloatArray(3)
        for (t in tris) {
            for (j in 0..2) {
                val o = mb.ix[t + j] * s
                xs[j] = (f(mb.v[o + 6]) - p.uMin[k]) * p.ku[k] * dens; ys[j] = (f(mb.v[o + 7]) - p.vMin[k]) * p.kv[k] * dens
            }
            val area = (xs[1] - xs[0]) * (ys[2] - ys[0]) - (xs[2] - xs[0]) * (ys[1] - ys[0])
            if (kotlin.math.abs(area) < 1e-9f) continue
            val bx0 = max(0, floor(min(xs[0], min(xs[1], xs[2]))).toInt()); val bx1 = min(tw - 1, floor(max(xs[0], max(xs[1], xs[2]))).toInt())
            val by0 = max(0, floor(min(ys[0], min(ys[1], ys[2]))).toInt()); val by1 = min(th - 1, floor(max(ys[0], max(ys[1], ys[2]))).toInt())
            for (yy in by0..by1) for (xx in bx0..bx1) {
                val cx = xx + 0.5f; val cy = yy + 0.5f
                val w0 = ((xs[1] - cx) * (ys[2] - cy) - (xs[2] - cx) * (ys[1] - cy)) / area
                val w1 = ((xs[2] - cx) * (ys[0] - cy) - (xs[0] - cx) * (ys[2] - cy)) / area
                val w2 = 1f - w0 - w1
                if (w0 > 1e-4f && w1 > 1e-4f && w2 > 1e-4f) { val q = yy * tw + xx; if (cov[q] < 100) cov[q]++ }
            }
        }
        var one = 0; var two = 0
        for (c in cov) { if (c >= 1) one++; if (c >= 2) two++ }
        return one > 0 && two > max(2, one / 25)
    }

    /** Squared distance from p to triangle (a, b, c) of [mb]; [bary] gets the closest point's weights. */
    private fun closest(mb: MeshBuilder, a: Int, b: Int, c: Int, px: Float, py: Float, pz: Float, out: FloatArray, bary: FloatArray): Float {
        val s = MeshBuilder.STRIDE; val v = mb.v
        val ax = f(v[a * s]); val ay = f(v[a * s + 1]); val az = f(v[a * s + 2])
        val bx = f(v[b * s]); val by = f(v[b * s + 1]); val bz = f(v[b * s + 2])
        val cx = f(v[c * s]); val cy = f(v[c * s + 1]); val cz = f(v[c * s + 2])
        val abx = bx - ax; val aby = by - ay; val abz = bz - az
        val acx = cx - ax; val acy = cy - ay; val acz = cz - az
        val apx = px - ax; val apy = py - ay; val apz = pz - az
        val d1 = abx * apx + aby * apy + abz * apz; val d2 = acx * apx + acy * apy + acz * apz
        fun set(u: Float, vv: Float, w: Float): Float {
            bary[0] = u; bary[1] = vv; bary[2] = w
            val qx = ax * u + bx * vv + cx * w - px; val qy = ay * u + by * vv + cy * w - py; val qz = az * u + bz * vv + cz * w - pz
            return qx * qx + qy * qy + qz * qz
        }
        if (d1 <= 0f && d2 <= 0f) return set(1f, 0f, 0f)
        val bpx = px - bx; val bpy = py - by; val bpz = pz - bz
        val d3 = abx * bpx + aby * bpy + abz * bpz; val d4 = acx * bpx + acy * bpy + acz * bpz
        if (d3 >= 0f && d4 <= d3) return set(0f, 1f, 0f)
        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) { val t = d1 / (d1 - d3); return set(1f - t, t, 0f) }
        val cpx = px - cx; val cpy = py - cy; val cpz = pz - cz
        val d5 = abx * cpx + aby * cpy + abz * cpz; val d6 = acx * cpx + acy * cpy + acz * cpz
        if (d6 >= 0f && d5 <= d6) return set(0f, 0f, 1f)
        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) { val t = d2 / (d2 - d6); return set(1f - t, 0f, t) }
        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) { val t = (d4 - d3) / ((d4 - d3) + (d5 - d6)); return set(0f, 1f - t, t) }
        val den = 1f / (va + vb + vc)
        val vv = vb * den; val w = vc * den
        return set(1f - vv - w, vv, w)
    }

    // ---------------------------------------------------------------- the Blender scene
    private fun albedoEmit(bits: Int, rgb: Int, layMean: FloatArray, out: FloatArray) {
        val layer = (bits and 255).coerceAtMost(Lay.COUNT)
        val emis = ((bits ushr 16) and 255) / 255f * 4f
        val fl = (bits ushr 24) and 255
        val metal = (fl and 15) / 15f; val mode = fl ushr 4
        val cr = (rgb and 255) / 255f; val cg = ((rgb shr 8) and 255) / 255f; val cb = ((rgb shr 16) and 255) / 255f
        val lm = layMean[layer]
        val br = cr * lm; val bg = cg * lm; val bb = cb * lm
        val dk = (1f - metal) + metal * 0.3f
        val ak = if (mode == Mode.WATER) 0.12f else dk
        out[0] = min(0.9f, br * ak); out[1] = min(0.9f, bg * ak); out[2] = min(0.9f, bb * ak)
        val ek = when (mode) {
            Mode.UNLIT -> 0.5f + emis
            Mode.CORE -> 0.3f + 0.45f * emis
            Mode.LAVA -> (1.15f + emis * 0.5f) * 0.8f
            Mode.WATER -> 0f
            else -> emis
        } * 0.7f
        out[3] = br * ek; out[4] = bg * ek; out[5] = bb * ek
    }

    private fun writeScene(file: File, w3: World3, comps: Array<LmCharts.Comps>, isChart: Array<BooleanArray>, uv2: Array<FloatArray>,
                           aw: Int, ah: Int, dens: Float, rects: List<Rect>, layMean: FloatArray) {
        val s = MeshBuilder.STRIDE
        val ae = FloatArray(6)
        // bake target: the charted pieces
        val bv = ArrayList<FloatArray>(); val bt = ArrayList<Int>()
        val ov = ArrayList<FloatArray>(); val ot = ArrayList<Int>()
        fun addMesh(mb: MeshBuilder, chart: (Int) -> Boolean, c: Int, liquid: Boolean) {
            val mapB = IntArray(mb.verts) { -1 }; val mapO = IntArray(mb.verts) { -1 }
            for (vi in 0 until mb.verts) {
                val o = vi * s
                if (liquid) {
                    val rgb = mb.v[o + 8]; val bits = mb.v[o + 9]
                    val cr = (rgb and 255) / 255f; val cg = ((rgb shr 8) and 255) / 255f; val cb = ((rgb shr 16) and 255) / 255f
                    val em = ((bits ushr 16) and 255) / 255f * 4f * 0.8f
                    ae[0] = cr * 0.15f; ae[1] = cg * 0.15f; ae[2] = cb * 0.15f; ae[3] = cr * em; ae[4] = cg * em; ae[5] = cb * em
                } else albedoEmit(mb.v[o + 9], mb.v[o + 8], layMean, ae)
                val pos = floatArrayOf(f(mb.v[o]), f(mb.v[o + 1]), f(mb.v[o + 2]), f(mb.v[o + 3]), f(mb.v[o + 4]), f(mb.v[o + 5]))
                if (chart(vi)) {
                    mapB[vi] = bv.size
                    bv += floatArrayOf(pos[0], pos[1], pos[2], pos[3], pos[4], pos[5], uv2[c][vi * 2] / aw, uv2[c][vi * 2 + 1] / ah, ae[0], ae[1], ae[2], ae[3], ae[4], ae[5])
                } else {
                    mapO[vi] = ov.size
                    ov += floatArrayOf(pos[0], pos[1], pos[2], pos[3], pos[4], pos[5], ae[0], ae[1], ae[2], ae[3], ae[4], ae[5])
                }
            }
            var t = 0
            while (t < mb.inn) {
                val a = mb.ix[t]; val b = mb.ix[t + 1]; val cc = mb.ix[t + 2]
                if (mapB[a] >= 0 && mapB[b] >= 0 && mapB[cc] >= 0) { bt += mapB[a]; bt += mapB[b]; bt += mapB[cc] }
                else if (mapO[a] >= 0 && mapO[b] >= 0 && mapO[cc] >= 0) { ot += mapO[a]; ot += mapO[b]; ot += mapO[cc] }
                t += 3
            }
        }
        for (c in w3.chunks.indices) { val cp = comps[c]; addMesh(w3.chunks[c], { vi -> isChart[c][cp.of[vi]] }, c, false) }
        // the dressing is not baked (the probe grid lights it), but it shades and lights what is
        for (d in w3.deco) addMesh(d, { false }, 0, false)
        addMesh(w3.far, { false }, 0, false)
        addMesh(w3.liquids(), { false }, 0, true)
        val st = w3.style
        fun cr(c: Int) = ((c shr 16) and 255) / 255f
        fun cg(c: Int) = ((c shr 8) and 255) / 255f
        fun cb(c: Int) = (c and 255) / 255f
        val sun = floatArrayOf(0.34f, 0.6f, 0.72f).also { val l = sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2]); for (i in 0..2) it[i] /= l }
        val size = 4 * (10 + 12 + bv.size * 14 + bt.size + ov.size * 12 + ot.size + w3.lights.size * 8 + rects.size * 4)
        val bb = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0x4C4D5331); bb.putInt(aw); bb.putInt(ah); bb.putFloat(dens)
        bb.putInt(bv.size); bb.putInt(bt.size / 3); bb.putInt(ov.size); bb.putInt(ot.size / 3); bb.putInt(w3.lights.size); bb.putInt(rects.size)
        for (c in intArrayOf(st.sky, st.ground)) { bb.putFloat(cr(c)); bb.putFloat(cg(c)); bb.putFloat(cb(c)) }
        bb.putFloat(cr(st.sun) * st.sunK); bb.putFloat(cg(st.sun) * st.sunK); bb.putFloat(cb(st.sun) * st.sunK)
        bb.putFloat(sun[0]); bb.putFloat(sun[1]); bb.putFloat(sun[2])
        for (q in bv) for (x in q) bb.putFloat(x)
        for (i in bt) bb.putInt(i)
        for (q in ov) for (x in q) bb.putFloat(x)
        for (i in ot) bb.putInt(i)
        for (l in w3.lights) { bb.putFloat(l.x); bb.putFloat(l.y); bb.putFloat(l.z); bb.putFloat(cr(l.col) * l.k); bb.putFloat(cg(l.col) * l.k); bb.putFloat(cb(l.col) * l.k); bb.putFloat(l.r); bb.putFloat(l.flicker.toFloat()) }
        for (r in rects) { bb.putInt(r.x); bb.putInt(r.y); bb.putInt(r.w); bb.putInt(r.h) }
        file.writeBytes(bb.array())
    }
}
