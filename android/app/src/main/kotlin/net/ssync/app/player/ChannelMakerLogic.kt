package net.ssync.app.player

import net.ssync.player.ChannelAir
import net.ssync.player.ChannelPick
import net.ssync.player.GuideChannelSpec
import net.ssync.player.VideoCatalog

/**
 * the make-a-channel editor's rules, the same as the web player's guide form
 * (webui/src/routes/player/-ui/guide-form.tsx): starters, library search,
 * picks and how a channel airs. kept apart from the screen so it's tested
 */
internal object ChannelMakerLogic {

    /** a new hand-picked channel: everything takes turns, one episode at a time, films any time */
    val PICKS_AIR = ChannelAir(rotate = true, blocks = 1, daypart = false)

    /** a channel saved before picks keeps how it aired: films in the evening */
    val OLD_AIR = ChannelAir(rotate = true, blocks = 1, daypart = true)

    data class Starter(
        val id: String,
        val label: String,
        val hint: String,
        /** null: pick one show for a start-to-finish marathon */
        val make: ((genres: List<String>) -> GuideChannelSpec)?,
    )

    private fun has(genres: List<String>, want: String): String =
        genres.firstOrNull { it.equals(want, ignoreCase = true) } ?: want

    val STARTERS: List<Starter> = listOf(
        Starter("picks", "Pick my own", "shows, films and YouTube, any mix") {
            GuideChannelSpec(kinds = emptyList(), air = PICKS_AIR)
        },
        Starter("cartoons", "Saturday morning cartoons", "animated shows fine for kids, two at a time") { g ->
            GuideChannelSpec(
                name = "Saturday morning",
                kinds = listOf("tv"),
                genres = listOf(has(g, "Animation")),
                kids = true,
                air = ChannelAir(rotate = true, blocks = 2, daypart = false),
            )
        },
        Starter("movies", "Movie night", "well-rated films around the clock") {
            GuideChannelSpec(
                name = "Movie night",
                kinds = listOf("movies"),
                minScore = 7.0,
                air = ChannelAir(rotate = true, blocks = 1, daypart = false),
            )
        },
        Starter("comfort", "Comfort TV", "comedies, two episodes at a time") { g ->
            GuideChannelSpec(
                name = "Comfort TV",
                kinds = listOf("tv"),
                genres = listOf(has(g, "Comedy")),
                air = ChannelAir(rotate = true, blocks = 2, daypart = false),
            )
        },
        Starter("new", "Just added", "whatever came in this month") {
            GuideChannelSpec(
                name = "Just added",
                kinds = listOf("movies", "tv"),
                addedDays = 30,
                air = ChannelAir(rotate = true, blocks = 1, daypart = true),
            )
        },
        Starter("show", "One show, start to finish", "every episode, in order", null),
    )

    /** something in the library a channel can pick */
    data class Pickable(
        val type: String, // show | movie | youtube
        val key: String, // "show:12"
        val title: String,
        val detail: String,
        val art: String?,
        val pick: ChannelPick,
    )

    fun pickables(
        catalog: VideoCatalog,
        showArt: (Int) -> String?,
        movieArt: (Int) -> String?,
        youtubeArt: (String?) -> String?,
    ): List<Pickable> {
        val shows = catalog.shows.map { s ->
            val p = ChannelPick.show(s.id)
            Pickable("show", p.key, s.title, listOfNotNull("Show", s.year?.toString()).joinToString(" · "),
                if (s.hasPoster) showArt(s.id) else null, p)
        }
        val movies = catalog.movies.map { m ->
            val p = ChannelPick.movie(m.id)
            Pickable("movie", p.key, m.title, listOfNotNull("Film", m.year?.toString()).joinToString(" · "),
                if (m.hasPoster) movieArt(m.id) else null, p)
        }
        // one entry per youtube channel, its art from its newest video
        val youtube = catalog.youtube
            .filter { !it.channelId.isNullOrBlank() }
            .groupBy { it.channelId!! }
            .map { (cid, videos) ->
                val first = videos.first()
                val p = ChannelPick.youtube(cid)
                Pickable("youtube", p.key, first.channelTitle?.takeIf { it.isNotBlank() } ?: cid,
                    "YouTube · ${videos.size} video${if (videos.size == 1) "" else "s"}",
                    youtubeArt(first.channelAvatar ?: first.thumbnailUrl), p)
            }
        return shows + movies + youtube
    }

    /** titles that start with the words first, then those that contain them */
    fun search(all: List<Pickable>, query: String, limit: Int = 8, onlyType: String? = null): List<Pickable> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val pool = if (onlyType == null) all else all.filter { it.type == onlyType }
        val starts = pool.filter { it.title.lowercase().startsWith(q) }
        val contains = pool.filter { it !in starts && it.title.lowercase().contains(q) }
        return (starts + contains).take(limit)
    }

    fun addPick(picks: List<ChannelPick>, pick: ChannelPick): List<ChannelPick> =
        if (picks.any { it.key == pick.key }) picks else picks + pick.copy(weight = pick.weight ?: 2)

    fun removePick(picks: List<ChannelPick>, key: String): List<ChannelPick> = picks.filterNot { it.key == key }

    fun setWeight(picks: List<ChannelPick>, key: String, weight: Int): List<ChannelPick> =
        picks.map { if (it.key == key) it.copy(weight = weight.coerceIn(1, 3)) else it }

    /** an empty set, or every season, means the whole show */
    fun setSeasons(picks: List<ChannelPick>, key: String, seasons: List<Int>, allSeasons: List<Int>): List<ChannelPick> =
        picks.map {
            if (it.key != key) it
            else it.copy(seasons = seasons.sorted().distinct().takeIf { s -> s.isNotEmpty() && s.toSet() != allSeasons.toSet() })
        }

    fun move(picks: List<ChannelPick>, key: String, by: Int): List<ChannelPick> {
        val i = picks.indexOfFirst { it.key == key }
        val j = i + by
        if (i < 0 || j !in picks.indices) return picks
        return picks.toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t }
    }

    /** "Everything takes turns" / "Shuffled" / "In order" */
    enum class Flow { TURNS, SHUFFLE, IN_ORDER }

    fun flowOf(spec: GuideChannelSpec): Flow = when {
        spec.order == "in_order" -> Flow.IN_ORDER
        spec.air?.rotate == false -> Flow.SHUFFLE
        else -> Flow.TURNS
    }

    fun withFlow(spec: GuideChannelSpec, flow: Flow): GuideChannelSpec {
        val air = spec.air ?: PICKS_AIR
        return when (flow) {
            Flow.TURNS -> spec.copy(order = "shuffle", air = air.copy(rotate = true))
            Flow.SHUFFLE -> spec.copy(order = "shuffle", air = air.copy(rotate = false))
            Flow.IN_ORDER -> spec.copy(order = "in_order", air = air.copy(rotate = false))
        }
    }

    /** the spec as it's saved: empty lists dropped, so an older server sees what it always did */
    fun forSave(spec: GuideChannelSpec): GuideChannelSpec = spec.copy(
        name = spec.name.trim(),
        picks = spec.picks?.takeIf { it.isNotEmpty() },
        exclude = spec.exclude?.takeIf { it.isNotEmpty() },
    )

    /** why it can't be saved yet, or null */
    fun problem(spec: GuideChannelSpec): String? = when {
        spec.name.isBlank() -> "Give the channel a name."
        spec.show == null && spec.kinds.isEmpty() && spec.picks.isNullOrEmpty() ->
            "Add a show, film or YouTube channel, or turn on a rule."
        else -> null
    }

    /** a channel being opened for a change: how it aired before picks existed, if it was made then */
    fun forEdit(spec: GuideChannelSpec): GuideChannelSpec =
        if (spec.air != null) spec else spec.copy(air = if (spec.picks.isNullOrEmpty()) OLD_AIR else PICKS_AIR)
}
