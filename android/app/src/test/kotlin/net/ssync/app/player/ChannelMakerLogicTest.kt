package net.ssync.app.player

import kotlinx.serialization.json.Json
import net.ssync.player.CatalogMovie
import net.ssync.player.CatalogShow
import net.ssync.player.CatalogYoutube
import net.ssync.player.ChannelAir
import net.ssync.player.ChannelPick
import net.ssync.player.GuideChannelSpec
import net.ssync.player.VideoCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelMakerLogicTest {
    private val catalog = VideoCatalog(
        shows = listOf(CatalogShow(id = 1, title = "Seinfeld"), CatalogShow(id = 2, title = "The Office")),
        movies = listOf(CatalogMovie(id = 7, title = "Close Encounters"), CatalogMovie(id = 8, title = "Se7en")),
        youtube = listOf(
            CatalogYoutube(id = "v1", channelId = "UCa", channelTitle = "Veritasium"),
            CatalogYoutube(id = "v2", channelId = "UCa", channelTitle = "Veritasium"),
        ),
    )
    private val all = ChannelMakerLogic.pickables(catalog, { null }, { null }, { null })

    @Test fun every_show_film_and_youtube_channel_can_be_picked_once() {
        assertEquals(listOf("show:1", "show:2", "movie:7", "movie:8", "youtube:UCa"), all.map { it.key })
        assertEquals("YouTube · 2 videos", all.last().detail)
    }

    @Test fun search_puts_titles_that_start_with_the_words_first() {
        assertEquals(listOf("Seinfeld", "Se7en", "Close Encounters"), ChannelMakerLogic.search(all, "se").map { it.title })
        assertEquals(listOf("Seinfeld"), ChannelMakerLogic.search(all, "se", onlyType = "show").map { it.title })
        assertTrue(ChannelMakerLogic.search(all, "  ").isEmpty())
    }

    @Test fun picks_add_once_tune_weight_seasons_and_order() {
        var picks = ChannelMakerLogic.addPick(emptyList(), ChannelPick.show(1))
        picks = ChannelMakerLogic.addPick(picks, ChannelPick.show(1))
        picks = ChannelMakerLogic.addPick(picks, ChannelPick.movie(7))
        assertEquals(2, picks.size)
        picks = ChannelMakerLogic.setWeight(picks, "show:1", 3)
        assertEquals(3, picks[0].weight)
        picks = ChannelMakerLogic.setSeasons(picks, "show:1", listOf(2, 1), listOf(1, 2, 3))
        assertEquals(listOf(1, 2), picks[0].seasons)
        // every season is the whole show
        picks = ChannelMakerLogic.setSeasons(picks, "show:1", listOf(1, 2, 3), listOf(1, 2, 3))
        assertNull(picks[0].seasons)
        picks = ChannelMakerLogic.move(picks, "movie:7", -1)
        assertEquals("movie:7", picks[0].key)
        assertEquals(listOf("show:1"), ChannelMakerLogic.removePick(picks, "movie:7").map { it.key })
    }

    @Test fun how_it_airs_maps_onto_order_and_rotate() {
        val base = GuideChannelSpec(name = "x", kinds = emptyList(), air = ChannelMakerLogic.PICKS_AIR)
        assertEquals(ChannelMakerLogic.Flow.TURNS, ChannelMakerLogic.flowOf(base))
        val shuffled = ChannelMakerLogic.withFlow(base, ChannelMakerLogic.Flow.SHUFFLE)
        assertEquals("shuffle", shuffled.order); assertEquals(false, shuffled.air?.rotate)
        val ordered = ChannelMakerLogic.withFlow(base, ChannelMakerLogic.Flow.IN_ORDER)
        assertEquals("in_order", ordered.order)
        assertEquals(ChannelMakerLogic.Flow.IN_ORDER, ChannelMakerLogic.flowOf(ordered))
    }

    @Test fun an_old_channel_keeps_its_evening_films_when_opened() {
        val old = GuideChannelSpec(name = "old", kinds = listOf("movies"))
        assertEquals(ChannelMakerLogic.OLD_AIR, ChannelMakerLogic.forEdit(old).air)
        val picked = old.copy(picks = listOf(ChannelPick.movie(7)))
        assertEquals(ChannelMakerLogic.PICKS_AIR, ChannelMakerLogic.forEdit(picked).air)
        val set = old.copy(air = ChannelAir(blocks = 3))
        assertEquals(3, ChannelMakerLogic.forEdit(set).air?.blocks)
    }

    @Test fun it_needs_a_name_and_something_on_it() {
        assertNotNull(ChannelMakerLogic.problem(GuideChannelSpec(name = " ", kinds = listOf("tv"))))
        assertNotNull(ChannelMakerLogic.problem(GuideChannelSpec(name = "x", kinds = emptyList())))
        assertNull(ChannelMakerLogic.problem(GuideChannelSpec(name = "x", kinds = emptyList(), picks = listOf(ChannelPick.movie(7)))))
        assertNull(ChannelMakerLogic.problem(GuideChannelSpec(name = "x", kinds = emptyList(), show = 1)))
    }

    @Test fun a_spec_round_trips_the_servers_shape_numbers_for_ids_words_for_youtube() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val spec = ChannelMakerLogic.forSave(
            GuideChannelSpec(
                name = " Mix ",
                kinds = emptyList(),
                picks = listOf(ChannelPick.show(1).copy(seasons = listOf(2)), ChannelPick.youtube("UCa", 1)),
                exclude = emptyList(),
                air = ChannelAir(rotate = true, blocks = 2, daypart = false),
            ),
        )
        val text = json.encodeToString(GuideChannelSpec.serializer(), spec)
        assertTrue(text, text.contains("\"id\":1") && text.contains("\"id\":\"UCa\""))
        assertTrue(text, text.contains("\"exclude\":null") && text.contains("\"name\":\"Mix\""))
        val back = json.decodeFromString(GuideChannelSpec.serializer(), text)
        assertEquals(spec, back)
        // a channel the web made, read whole: editing it on the tv keeps every pick
        val web = """{"name":"w","kinds":[],"picks":[{"type":"movie","id":7,"weight":3}],"air":{"rotate":false,"blocks":1,"daypart":true}}"""
        val read = json.decodeFromString(GuideChannelSpec.serializer(), web)
        assertEquals("movie:7", read.picks?.single()?.key)
        assertEquals(3, read.picks?.single()?.weight)
        assertEquals(true, read.air?.daypart)
    }
}
