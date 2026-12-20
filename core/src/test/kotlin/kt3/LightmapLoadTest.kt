package kt3

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every level's light, baked in Blender, still fits its geometry on every difficulty (the
 * difficulty-only pieces live outside the baked chunks). When this fails, World3 changed after the
 * bake: run tools/bake_all.sh (for the levels named) or the game quietly falls back to live light.
 */
class LightmapLoadTest {
    @Test
    fun everyLevelLoads() {
        if (System.getenv("KT3_NOLM") != null) return
        val bad = ArrayList<String>()
        for (i in Levels.all.indices) for (d in intArrayOf(Diff.NORMAL, Diff.HARD, Diff.NIGHTMARE)) {
            val w = World3(Levels.all[i], d)
            val lm = Lightmap.load(w)
            if (lm == null) { bad += "L$i/d$d"; continue }
            // every vertex of every chunk got its place in the atlas
            for (c in w.chunks.indices) if (w.chunks[c].verts > 0 && lm.uv2[c]?.size != w.chunks[c].verts * 2) bad += "L$i/d$d chunk $c"
        }
        assertTrue(bad.isEmpty(), "baked light missing or out of date: ${bad.take(20)}")
    }
}
