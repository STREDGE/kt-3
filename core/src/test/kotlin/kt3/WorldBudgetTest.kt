package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Triangle budget of the static 3D world on every level: the rock (chunks, baked), the
 * dressing (deco, the Blender kit) and the far view. The worst 16x16 chunk of dressing is
 * what the phone draws most of when it looks at one spot; it has to stay well inside what an
 * Adreno draws at 120 frames a second (with the shadow pass, twice).
 */
class WorldBudgetTest {
    private fun tris(mb: MeshBuilder) = mb.inn / 3

    @Test
    fun budget() {
        var worstChunk = 0; var worstLevel = -1
        var worstFar = 0
        val verbose = System.getenv("WORLDSTATS") != null
        for (lv in Levels.all) {
            val w = World3(lv, Diff.HARD)
            val rock = w.chunks.sumOf { tris(it) }
            val deco = w.deco.sumOf { tris(it) } + w.fine.sumOf { tris(it) }
            val far = tris(w.far)
            // a view takes in about four chunks: rock and dressing together
            val perChunk = w.chunks.indices.maxOf { tris(w.chunks[it]) + tris(w.deco[it]) + tris(w.fine[it]) }
            if (perChunk > worstChunk) { worstChunk = perChunk; worstLevel = lv.index }
            worstFar = maxOf(worstFar, far)
            if (verbose) println("budget L%02d %-22s rock %6d  deco %6d  far %6d  worst chunk %6d".format(lv.index, lv.name, rock, deco, far, perChunk))
            val pick = System.getenv("WORLDPIECES")?.split(',')?.map { it.trim().toInt() }
            if (pick != null && lv.index in pick) w.pieceTris?.entries?.sortedByDescending { it.value }?.take(14)?.forEach { println("    piece %-14s %7d".format(it.key, it.value)) }
        }
        println("budget: worst chunk $worstChunk tris (level $worstLevel), worst far view $worstFar tris")
        assertTrue(worstChunk < 160_000, "a chunk of $worstChunk triangles (level $worstLevel)")
        assertTrue(worstFar < 400_000, "a far view of $worstFar triangles")
    }
}
