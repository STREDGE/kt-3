package kt3

import kotlin.math.abs

/** Enclose the caster's current pose in a world-space box without allocating or transforming eight corners.
 * The absolute linear part gives the half extents even for mirrored scales and composed limb transforms. */
internal fun Frustum3.visibleCaster(mesh: Mesh3, m: FloatArray, padding: Float): Boolean {
    val x = (mesh.minX + mesh.maxX) * 0.5f
    val y = (mesh.minY + mesh.maxY) * 0.5f
    val z = (mesh.minZ + mesh.maxZ) * 0.5f
    val hx = (mesh.maxX - mesh.minX) * 0.5f
    val hy = (mesh.maxY - mesh.minY) * 0.5f
    val hz = (mesh.maxZ - mesh.minZ) * 0.5f
    val cx = m[0] * x + m[4] * y + m[8] * z + m[12]
    val cy = m[1] * x + m[5] * y + m[9] * z + m[13]
    val cz = m[2] * x + m[6] * y + m[10] * z + m[14]
    val rx = abs(m[0]) * hx + abs(m[4]) * hy + abs(m[8]) * hz + padding
    val ry = abs(m[1]) * hx + abs(m[5]) * hy + abs(m[9]) * hz + padding
    val rz = abs(m[2]) * hx + abs(m[6]) * hy + abs(m[10]) * hz + padding
    return visible(cx - rx, cy - ry, cz - rz, cx + rx, cy + ry, cz + rz)
}
