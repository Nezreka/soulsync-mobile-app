package net.ssync.app.player.city

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * dec 23, the shield: at the railway the northern lights and the clouds went
 * off and on many times a second. the scene draws more art than the shelf's
 * budget, so every load threw out what the next frame drew first: the sky
 */
class SpriteShelfTest {
    private val frame = 16_666_667L
    private val second = 1_000_000_000L

    /** draws [scene] for [frames] frames as the city does: ask, and take in what was missing. returns (loads, blanks after the first second) */
    private fun draw(shelf: SpriteShelf<Int>, scene: List<Pair<String, Int>>, frames: Int, from: Long = 0): Pair<Int, Int> {
        var loads = 0
        var blanks = 0
        for (f in 0 until frames) {
            val now = from + f * frame
            for ((file, size) in scene) {
                if (shelf.get(file, now) != null) continue
                loads++
                if (now - from > second) blanks++
                shelf.put(file, size, now)
            }
        }
        return loads to blanks
    }

    @Test
    fun aSceneBiggerThanTheBudgetLoadsEachPictureOnce() {
        // the railway at christmas, in MB: the sky, ridges and clouds first, then the castle, the train and the street's lights
        val scene = listOf("polar" to 1, "cirrus" to 1, "cirrus-m" to 1, "ridge" to 2, "ridge-m" to 2, "towers" to 4, "castle" to 4, "cove" to 2) +
            (0 until 12).map { "street-$it" to 1 }
        val need = scene.sumOf { it.second }
        val shelf = SpriteShelf<Int>(budget = 24) { it.toLong() }
        assertTrue("the scene is over the budget", need > 24)
        val (loads, blanks) = draw(shelf, scene, 600)
        assertEquals("nothing goes out while it's drawn", 0, blanks)
        assertEquals("each picture loads once", scene.size, loads)
        assertEquals(need.toLong(), shelf.size().second)
    }

    @Test
    fun whatLeftTheScreenMakesRoomOldestFirst() {
        val shelf = SpriteShelf<Int>(budget = 10) { it.toLong() }
        shelf.put("first", 4, 0)
        shelf.put("second", 4, 1 * second)
        // on the screen a moment ago: over the budget rather than thrown out
        shelf.put("third", 4, 2 * second)
        assertEquals(3 to 12L, shelf.size())
        // first and second passed by, third is still drawn
        val later = 2 * second + SpriteShelf.KEEP_NS
        assertNotNull(shelf.get("third", later))
        shelf.put("fourth", 4, later)
        assertNull("the oldest goes", shelf.get("first", later))
        assertNull(shelf.get("second", later))
        assertNotNull(shelf.get("third", later))
        assertNotNull(shelf.get("fourth", later))
        assertEquals(2 to 8L, shelf.size())
    }

    @Test
    fun aStreetOfPassingCarsStaysNearTheBudget() {
        val shelf = SpriteShelf<Int>(budget = 20) { it.toLong() }
        var most = 0L
        // a new car every second, each in sight for 8: an hour of them
        for (s in 0 until 3600) {
            val now = s * second
            for (car in maxOf(0, s - 7)..s) if (shelf.get("car-$car", now) == null) shelf.put("car-$car", 1, now)
            most = maxOf(most, shelf.size().second)
        }
        assertEquals("room is made as cars pass", 20L, most)
    }

    @Test
    fun aPictureLoadedTwiceCountsOnce() {
        val shelf = SpriteShelf<Int>(budget = 10) { it.toLong() }
        shelf.put("a", 4, 0)
        shelf.put("a", 4, 1)
        assertEquals(1 to 4L, shelf.size())
        shelf.clear()
        assertEquals(0 to 0L, shelf.size())
    }

    // ------------------------------------------------------------ the light masks

    @Test
    fun onlyTheLitPartOfAMaskIsDrawn() {
        val mask = CityPack.Sprite("sprites/emit-a-2.png", 540.0, 540.0, lit = CityPack.Lit("sprites/lit/emit-a-2.png", 0.5, 0.8, 0.25, 0.05))
        assertEquals(CityPack.Light("sprites/lit/emit-a-2.png", 640.0, 864.0, 270.0, 54.0), mask.light(100.0, 0.0, 1080.0, 1080.0))
        // nothing in it is lit: nothing to load or draw
        assertNull(CityPack.Sprite("sprites/emit-a-3.png", 540.0, 540.0, lit = CityPack.Lit("", 0.0, 0.0, 0.0, 0.0)).light(0.0, 0.0, 1080.0, 1080.0))
        // a pack from before the lit parts were cut: the whole mask, as it was
        assertEquals(CityPack.Light("sprites/emit-a-0.png", 100.0, 0.0, 1080.0, 1080.0), CityPack.Sprite("sprites/emit-a-0.png", 360.0, 360.0).light(100.0, 0.0, 1080.0, 1080.0))
    }

    @Test
    fun aPackSaysWhichPartOfAMaskIsLit() {
        val json = org.json.JSONObject(javaClass.classLoader!!.getResource("city/city.json")!!.readText())
        val sprites = json.getJSONObject("sprites")
        sprites.put("emit-world-night-3-2", org.json.JSONObject("""{"file":"sprites/emit-world-night-3-2.png","w":540,"h":540,"lit":{"file":"sprites/lit/emit-world-night-3-2.png","x":0.07778,"y":0.84444,"w":0.39444,"h":0.03333}}"""))
        sprites.put("emit-world-night-3-3", org.json.JSONObject("""{"file":"sprites/emit-world-night-3-3.png","w":270,"h":270,"lit":{"w":0,"h":0}}"""))
        val pack = CityPack.parse(json.toString())!!
        val lit = pack.sprites.getValue("emit-world-night-3-2").light(0.0, 0.0, 1080.0, 1080.0)!!
        assertEquals("sprites/lit/emit-world-night-3-2.png", lit.file)
        assertEquals(84.0, lit.x, 0.01)
        assertEquals(912.0, lit.y, 0.01)
        assertEquals(426.0, lit.w, 0.01)
        assertEquals(36.0, lit.h, 0.01)
        assertNull(pack.sprites.getValue("emit-world-night-3-3").light(0.0, 0.0, 1080.0, 1080.0))
        assertNull("other art has no lit part", pack.sprites.getValue("towers").lit)
        // the trimmed file has a box of its own, so another pack's copy is still refused
        val box = PackFreshness.boxes(pack).getValue("sprites/lit/emit-world-night-3-2.png")
        assertTrue(PackFreshness.shapeAgrees(213, 18, box.first, box.second))
        assertTrue("the 2/3 cut too", PackFreshness.shapeAgrees(142, 12, box.first, box.second))
    }
}
