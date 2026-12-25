package net.ssync.app.player

/** what Now Playing shows in the middle: the cover, or a visualizer. one choice, made in Settings or in the player */
internal object MusicVisual {
    const val COVER = "cover"

    /** the choices of older versions, which showed nothing. aurora was what nobody had picked, so it's the cover */
    private val OLD = mapOf(
        "bars" to DesktopVisualizerTheme.BARSCOPE,
        "wave" to DesktopVisualizerTheme.WAVES,
        "pulse" to DesktopVisualizerTheme.BLOOM,
        "ambient" to DesktopVisualizerTheme.NEBULA,
    )

    val CHOICES: List<Pair<String, String>> = listOf(COVER to "Cover") + DesktopVisualizerTheme.entries.map { it.id to it.label }

    /** [saved] is this version's choice, [old] what an older one left */
    fun read(saved: String?, old: String?): String = when {
        saved == null -> OLD[old]?.id ?: COVER
        theme(saved) != null -> saved
        else -> COVER
    }

    /** null: the cover */
    fun theme(id: String?): DesktopVisualizerTheme? = DesktopVisualizerTheme.entries.firstOrNull { it.id == id }

    fun of(p: DeviceDisplayPrefs): DesktopVisualizerTheme? = theme(p.musicVisual)

    /** the visualizer on now, or the one that comes back when it's switched on */
    fun last(p: DeviceDisplayPrefs): DesktopVisualizerTheme = of(p) ?: theme(p.lastVisual) ?: DesktopVisualizerTheme.BARSCOPE

    fun pick(p: DeviceDisplayPrefs, id: String): DeviceDisplayPrefs =
        p.copy(musicVisual = theme(id)?.id ?: COVER, lastVisual = (theme(id) ?: last(p)).id)

    /** between the cover and the visualizer */
    fun toggled(p: DeviceDisplayPrefs): DeviceDisplayPrefs = pick(p, if (of(p) == null) last(p).id else COVER)

    /** on to the next visualizer */
    fun stepped(p: DeviceDisplayPrefs): DeviceDisplayPrefs =
        pick(p, DesktopVisualizerTheme.entries.let { it[(it.indexOf(last(p)) + 1) % it.size] }.id)
}
