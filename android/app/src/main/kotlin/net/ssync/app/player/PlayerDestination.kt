package net.ssync.app.player

import net.ssync.player.OwnedBook
import net.ssync.player.PodcastSub

sealed interface PlayerDestination {
    data object Home : PlayerDestination
    data object Guide : PlayerDestination
    data object Calendar : PlayerDestination
    data object Downloads : PlayerDestination
    data object AdminUsers : PlayerDestination
    data object Movies : PlayerDestination
    /** a library with a page of its own: its Movies or TV Shows page, only its titles */
    data class Library(val library: net.ssync.player.PlayerLibrary) : PlayerDestination
    /** a home videos library: on this day, its albums and the timeline by month */
    data class HomeVideos(val library: net.ssync.player.PlayerLibrary) : PlayerDestination
    /** one folder of a home videos library, oldest first */
    data class HomeVideoAlbum(
        val library: net.ssync.player.PlayerLibrary,
        val album: net.ssync.player.HomeAlbum,
    ) : PlayerDestination
    data class MovieDetail(val movieId: Int) : PlayerDestination
    data class CollectionDetail(
        val collection: net.ssync.player.StudioCollection,
    ) : PlayerDestination
    /** every collection studio shelf, home's see all, grouped like the web page */
    data object AllCollections : PlayerDestination
    data object Tv : PlayerDestination
    data class ShowDetail(
        val showId: Int,
        val initialSeason: Int? = null,
        val highlightEpisode: Int? = null,
    ) : PlayerDestination
    data class EpisodeDetail(val showId: Int, val episodeId: Int) : PlayerDestination
    data class PersonDetail(val tmdbId: Int, val name: String) : PlayerDestination
    /** a movie or show that isn't in the library: its page, with Request where Play would be */
    data class UnownedTitle(
        val kind: String,
        val tmdbId: Int,
        val title: String,
        val posterUrl: String? = null,
    ) : PlayerDestination
    data object Music : PlayerDestination
    data object Playlists : PlayerDestination
    /** [seed]: the name and picture the card already had, drawn at once */
    data class ArtistDetail(val artistId: Int, val seed: ArtistSeed? = null) : PlayerDestination
    /** [seed]: what the card that opened it already showed, drawn at once
     *  while the album loads (a slow server is never a blank screen) */
    data class AlbumDetail(
        val albumId: Int,
        val highlightTrackId: Int? = null,
        val seed: AlbumSeed? = null,
    ) : PlayerDestination
    data class PlaylistDetail(val playlistId: Int) : PlayerDestination
    /** one of soulsync's own playlists (daily mixes, moods, flow): its key and name */
    data class DiscoverPlaylistDetail(val key: String, val title: String = "") : PlayerDestination
    /** everything the library has of a genre */
    data class MusicGenre(val name: String) : PlayerDestination
    data class MusicLabel(val name: String) : PlayerDestination
    /** one of the player's moods, by its music channel's id */
    data class MusicMood(val id: String, val name: String) : PlayerDestination
    /** a folder of the library, by the server's name for the place. [songs]: how many are under it */
    data class MusicFolder(val path: String, val name: String, val songs: Int? = null) : PlayerDestination
    data object YouTube : PlayerDestination
    /** [focusVideoId]: open on that video (recently added): it's focused and marked */
    data class YouTubeChannel(
        val channelId: String,
        val title: String,
        val focusVideoId: String? = null,
    ) : PlayerDestination
    data object VideoPlaylists : PlayerDestination
    data object Podcasts : PlayerDestination
    data class PodcastDetail(val sub: PodcastSub) : PlayerDestination
    data object Audiobooks : PlayerDestination
    data class AudiobookDetail(val book: OwnedBook) : PlayerDestination
    data object Watchlist : PlayerDestination
    /** everything this profile rated, newest first or by stars */
    data object YourRatings : PlayerDestination
    data object WatchingNow : PlayerDestination
    data class StartWatchParty(
        val itemType: String,
        val itemId: String,
        val title: String,
        val artwork: String? = null,
        val backdrop: String? = null,
        /** an episode's "S1 E2 · title" */
        val subtitle: String? = null,
        val showId: Int? = null,
    ) : PlayerDestination
    /** the profile's games: continue playing, live now, favorites, a row per console */
    data object Games : PlayerDestination
    data class GameDetail(val gameId: Int) : PlayerDestination

    /** one console's games, all of them (tv) */
    data class GameSystem(val code: String) : PlayerDestination
    data object Search : PlayerDestination
    data class SearchQuery(val query: String) : PlayerDestination
    /** hear: hold the phone up to a song and find out what it is */
    data object Hear : PlayerDestination
    data object Settings : PlayerDestination
    /** the bell's list: this profile's notifications */
    data object Notifications : PlayerDestination
    /** friends, the playlists people published, and the ones you keep from other servers */
    data object Social : PlayerDestination
    /** somebody's page. [seed]: what the card that opened it knew */
    data class SocialProfile(val handle: String, val seed: net.ssync.player.social.Person? = null) : PlayerDestination {
        constructor(person: net.ssync.player.social.Person) : this(person.handle, person)
    }
    /** your own page, being made or changed */
    data object SocialEdit : PlayerDestination
    /** a friend, and what you wrote to each other */
    data class SocialTalk(val handle: String, val seed: net.ssync.player.social.Person? = null) : PlayerDestination
    /** a playlist somebody published */
    data class CatalogPlaylist(val entry: net.ssync.player.social.CatalogEntry) : PlayerDestination
    /** everything somebody published, and their page when they have one */
    data class CatalogBy(val owner: String) : PlayerDestination
    /** a followed playlist that plays from the server it's on */
    data class FollowedPlaylist(val followId: Int, val name: String = "", val cover: String? = null) : PlayerDestination
    /** something someone sent this profile (or it sent), as a card */
    data class ShareDetail(val shareId: Int) : PlayerDestination
}

enum class BottomTab(val label: String) {
    HOME("Home"),
    GUIDE("Guide"),
    MOVIES("Movies"),
    TV("TV"),
    MUSIC("Music"),
    MORE("More"),
}

/** an album as the card that opened it knew it: enough to draw the page's top at once */
data class AlbumSeed(
    val title: String,
    val artist: String? = null,
    val artUrl: String? = null,
    val year: Int? = null,
    val trackCount: Int = 0,
)

/** an album's cover the way its page draws it (seeds use the same, so nothing swaps in) */
internal fun albumCoverUrl(api: net.ssync.player.PlayerApiClient, albumId: Int, imageUrl: String?): String? =
    api.artwork.resolve(imageUrl) ?: api.artwork.albumArtwork(albumId)

/** the seed an album card can hand its page */
internal fun net.ssync.player.LibAlbum.toSeed(api: net.ssync.player.PlayerApiClient): AlbumSeed =
    AlbumSeed(title = title, artist = artistName, artUrl = albumCoverUrl(api, id, imageUrl), year = year, trackCount = trackCount)

/** an artist as the card that opened it knew it */
data class ArtistSeed(val name: String, val imageUrl: String? = null)

/** the seed an artist card can hand its page (the picture the page itself draws) */
internal fun net.ssync.player.LibArtist.toSeed(api: net.ssync.player.PlayerApiClient): ArtistSeed =
    ArtistSeed(name = name, imageUrl = api.artwork.resolve(imageUrl ?: remoteImageUrl))
