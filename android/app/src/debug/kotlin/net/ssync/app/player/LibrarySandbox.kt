package net.ssync.app.player

/** a small library nobody has, for the pictures: what the pocket player's lists ask for */
internal object LibrarySandbox {
    private val first = listOf("Amber", "Broken", "Copper", "Distant", "Electric", "Fallen", "Golden", "Hollow", "Ivory", "Jade", "Kinetic", "Lunar", "Midnight", "Northern", "Open", "Paper", "Quiet", "Rusty", "Silver", "Tidal", "Umber", "Velvet", "Wild", "Yellow", "Zero")
    private val second = listOf("Harbour", "Pines", "Signal", "Tides")
    private val names = first.flatMap { a -> second.map { b -> "$a $b" } }

    private fun album(i: Int) = """{"id": $i, "title": "${names[i * 7 % names.size]}", "artist_name": "${names[i % names.size]}", "tracks_present": 9, "year": ${1994 + i % 30}}"""

    fun answer(path: String): String? = when {
        path.endsWith("/library/v2/artists") -> """{"artists": [${names.mapIndexed { i, n -> """{"id": ${i + 1}, "name": "$n"}""" }.joinToString()}], "pagination": {"has_next": false}}"""
        path.endsWith("/library/v2/albums") -> """{"albums": [${(1..60).joinToString { album(it) }}], "pagination": {"has_next": false, "total_count": 60}}"""
        path.endsWith("/library/v2/recent-albums") -> """{"success": true, "albums": [${(3..20).joinToString { album(it) }}]}"""
        "/library/v2/artists/" in path -> """{"artist": {"id": 5, "name": "${names[4]}", "albums": [${(4..9).joinToString { album(it) }}]}}"""
        "/library/v2/albums/" in path -> path.substringAfterLast('/').toIntOrNull()?.let { id ->
            """{"album": {"id": $id, "title": "${names[id * 7 % names.size]}", "primary_artist": {"id": 5, "name": "${names[id % names.size]}"}, "tracks": [${
                (1..9).joinToString { """{"id": ${id * 100 + it}, "title": "${names[(id + it * 11) % names.size]}", "file_count": 1}""" }
            }]}}"""
        }
        path.endsWith("/player/playlists") -> """{"success": true, "yours": [{"id": 1, "name": "Liked Songs", "liked": true, "track_count": 212}, {"id": 2, "name": "Sunday drive with the windows all the way down", "track_count": 41},
            {"id": 3, "name": "Kitchen", "track_count": 88}, {"id": 4, "name": "Running", "track_count": 60}], "mirrored": []}"""
        path.endsWith("/player/music-channels") -> """{"channels": [{"id": "v:calm", "name": "Calm", "kind": "vibe", "tracks": [[7, "Low Water", "Quiet Tides", 200, 14]]}, {"id": "g:house", "name": "House", "kind": "genre", "tracks": [[8, "Night Bus", "Electric Pines", 200, 12]]}]}"""
        path.endsWith("/player/music/listening") -> """{"success": true, "recent": [{"album_id": 12, "title": "Copper Tides", "artist": "Velvet Signal"}], "heavy_rotation": [{"artist_id": 5, "name": "Broken Harbour", "plays": 9}], "all_time_artists": []}"""
        else -> null
    }
}
