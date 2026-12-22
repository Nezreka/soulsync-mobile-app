package net.ssync.player

/**
 * a game's name as its box says it. a library is named by its files, and files
 * are named for sorting: "Elder Scrolls V, The - Skyrim (World) (En,Fr,De)".
 */
object GameNames {
    private val tags = Regex("""\s*(\([^()]*\)|\[[^\[\]]*])""")
    private val article = Regex("""^(.+?), (The|A|An|Les|Le|La|Die|Der|Das)(?=$| - |: )""")

    fun shown(name: String): String {
        val bare = name.replace(tags, " ").replace(Regex("\\s+"), " ").trim()
        val whole = article.replace(bare) { "${it.groupValues[2]} ${it.groupValues[1]}" }
        // the first dash is a subtitle's; any after it are the name's own
        return whole.replaceFirst(" - ", ": ").ifBlank { name }
    }
}
