package net.ssync.player

/** what can stand in the row under the song on a phone. More comes after them, always, and has the rest */
enum class BarButton(val id: String, val word: String, val what: String) {
    LYRICS("lyrics", "Lyrics", "The words, line by line"),
    VISUALS("visuals", "Visuals", "A picture that moves with the music"),
    SKINS("skins", "Skins", "How the player looks"),
    QUEUE("queue", "Queue", "What comes next"),
    RADIO("radio", "Radio", "Goes on with songs that sound like this one"),
    ADVENTURE("adventure", "Adventure", "A path of songs from this one to another"),
    DJ("picks", "DJ", "Picks songs that fit and plays them next"),
    // it was called DJ before there was one
    MIX("dj", "Mix", "How one song goes into the next"),
    EQUALIZER("equalizer", "Equalizer", "Presets, your headphones, or a curve of your own"),
    PLAYLIST("playlist", "Add to", "Puts the song on a playlist"),
    TOGETHER("together", "Together", "Everyone hears the same song at once"),
    SLEEP("sleep", "Sleep", "Stops after a while"),
    ALBUM("album", "Album", "The album this song is from"),
    ARTIST("artist", "Artist", "The page of who made it"),
}

/** which of them somebody picked, and in what order */
object PlayerBar {
    const val MOST = 5
    val USUAL = listOf(BarButton.LYRICS, BarButton.VISUALS, BarButton.SKINS, BarButton.DJ, BarButton.QUEUE)

    /** null: never picked. "" is somebody who wants none of them */
    fun read(saved: String?): List<BarButton> {
        if (saved == null) return USUAL
        if (saved.isBlank()) return emptyList()
        val known = saved.split(',').mapNotNull { id -> BarButton.entries.firstOrNull { it.id == id } }.distinct().take(MOST)
        // only names this version doesn't know
        return known.ifEmpty { USUAL }
    }

    fun write(bar: List<BarButton>): String = bar.joinToString(",") { it.id }

    /** in it goes out, out it goes in at the end. null: there's no room for it */
    fun tapped(bar: List<BarButton>, button: BarButton): List<BarButton>? = when {
        button in bar -> bar - button
        bar.size >= MOST -> null
        else -> bar + button
    }
}
