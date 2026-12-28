package net.ssync.player

/** which of a show's episodes to ask for. [id] is the server's word for it */
enum class ShowSeasons(val id: String) {
    ALL("all"),
    FIRST("first_season"),
    LATEST("latest_season"),

    /** nothing that's out already */
    NEW("future"),
    ;

    /** new episodes come along until somebody says no. trying a first season starts without them */
    val withNewEpisodes: Boolean get() = this != FIRST
}
