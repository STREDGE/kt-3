package kt3

import kotlin.math.abs

/** Bounds in index order so a single draw can skip both ends of the vista. */
internal class FarRanges3(mesh: MeshBuilder) {
    private companion object {
        const val BLOCK = 512 * 3
        // SWAY moves vertices by up to 0.07 in X and 0.042 in Z in both passes.
        const val PAD = 0.1f
    }

    private val total = mesh.inn
    private val blocks = (total + BLOCK - 1) / BLOCK
    private val bounds = FloatArray(blocks * 6)
    var offsetBytes = 0
        private set

    init {
        val v = mesh.v
        val ix = mesh.ix
        for (block in 0 until blocks) {
            var x0 = Float.POSITIVE_INFINITY; var y0 = x0; var z0 = x0
            var x1 = Float.NEGATIVE_INFINITY; var y1 = x1; var z1 = x1
            val start = block * BLOCK
            for (i in start until minOf(start + BLOCK, total)) {
                val k = ix[i] * MeshBuilder.STRIDE
                val x = Float.fromBits(v[k]); val y = Float.fromBits(v[k + 1]); val z = Float.fromBits(v[k + 2])
                x0 = minOf(x0, x); y0 = minOf(y0, y); z0 = minOf(z0, z)
                x1 = maxOf(x1, x); y1 = maxOf(y1, y); z1 = maxOf(z1, z)
            }
            val b = block * 6
            bounds[b] = x0 - PAD; bounds[b + 1] = y0 - PAD; bounds[b + 2] = z0 - PAD
            bounds[b + 3] = x1 + PAD; bounds[b + 4] = y1 + PAD; bounds[b + 5] = z1 + PAD
        }
    }

    // For a symmetric perspective, row 0 is right / tan(half horizontal FOV).
    // Its Z component divided by its squared length gives the corner ray's
    // horizontal contribution to Z. Row 1 gives the vertical contribution.
    private fun cornerZ(vp: FloatArray, row: Int): Float {
        val x = vp[row]; val y = vp[row + 4]; val z = vp[row + 8]
        return abs(z) / (x * x + y * y + z * z)
    }

    private fun visible(cam: Cam3, block: Int, zMin: Float, zMax: Float): Boolean {
        val b = block * 6
        if (bounds[b + 2] > zMax || bounds[b + 5] < zMin) return false
        return cam.visible(bounds[b], bounds[b + 1], bounds[b + 2], bounds[b + 3], bounds[b + 4], bounds[b + 5])
    }

    /** Returns the index count for the active frustum and sets the GLES byte offset. */
    fun select(cam: Cam3, vp: FloatArray = cam.vp): Int {
        offsetBytes = 0
        // A tall block entirely behind the eye can still straddle all six planes.
        // Only reject on world Z when every ray points to the same side.
        val spread = cornerZ(vp, 0) + cornerZ(vp, 1) + 1e-4f
        val zMin = if (vp[11] > spread) cam.ez else Float.NEGATIVE_INFINITY
        val zMax = if (vp[11] < -spread) cam.ez else Float.POSITIVE_INFINITY
        var first = 0
        while (first < blocks && !visible(cam, first, zMin, zMax)) first++
        if (first == blocks) return 0
        var last = blocks - 1
        while (last > first && !visible(cam, last, zMin, zMax)) last--
        val start = first * BLOCK
        offsetBytes = start * Int.SIZE_BYTES
        return minOf(total, (last + 1) * BLOCK) - start
    }
}
