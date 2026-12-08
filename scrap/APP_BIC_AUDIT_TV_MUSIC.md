# TV music: what a remote couldn't reach (Dec 8, branch app-tv-music)

Boulder: "cant access any of the buttons like likeing or the '...' on any track row. its not designed to work for tv apparently. i imagine that issue is global for music". Also: an album opened from Home showed nothing for ~20 s.

## Why
A music track row is one focusable (clickable/combinedClickable) with its like and ⋯ buttons nested inside it. Compose's focus search on a remote looks for the next focusable *beside* the focused rect, never inside it, so Right from a row went past the buttons (or nowhere), and the buttons were unreachable on every music screen.

## Per screen (before)

| Screen | Row composable | Like | ⋯ | Long press / Menu | Other |
|---|---|---|---|---|---|
| Album page (all albums on tv, incl. Home's Recently Added Music) | CinemaAlbumDetailScreen rows | unreachable | unreachable | long press only | Request badge (missing songs) unreachable, no focus ring |
| Artist page, Popular tracks | CinemaArtistDetailScreen rows | none at all (any device) | none | none | |
| Tracks tab, playlists, Liked Songs, mixes / discover playlists | MusicTrackRow | unreachable | unreachable | long press only | |
| Search, Songs | SearchSongRow | none (any device) | none | none | a decorative play icon |
| TV now playing, up next | TvMusicNowPlaying rows | n/a (rows select a song) | n/a | n/a | fine |
| Queue edit | AudioQueueEdit | n/a | n/a | n/a | not touched |
| Phone album page | AlbumDetailScreen (MusicScreens) | tv never shows it | | | not touched |

## Fixed (after)
One rule for every music track row (MusicTrackActions.kt `TvTrackRowFocus`, `tvTrackRow`, `tvRowAction`, pure `TvTrackRowKeys`):
- the row is one stop, OK plays from that song;
- Right from the row walks to its like, Right again to ⋯ (40 dp on tv, each its own stop with the white ring); Right on ⋯ stays put; Left from like goes back to the row;
- Up/Down from the row move row to row (unchanged geometric search; the row never hands Up/Down to its buttons);
- Menu (and long press, as before) opens the same sheet as ⋯;
- a row whose button has focus only tints, so the button's own white ring is the one white mark: the album and popular-track rows by `trackRowPaint`, and MusicTrackRow / search songs by `tvRowArtFocus` (DpadFocusable `selfOnly`: the ring and lift only while the row itself is focused);
- a held Left that came back from the heart parks on the row (no run into the sidebar), a held Menu opens the sheet once, a held Right stays on the row; Up/Down from a heart or ⋯ move exactly as the row would (Up from the first song's heart reaches Play);
- a missing song's row can't take focus: its Request badge is the stop, the row never paints white over it, and Left from the badge goes on as normal (no handoff to a row that can't take focus);
- hearts and ⋯ name their song ("Like <title>", "More for <title>");
- Album page: the Request badge on a missing song is the row's action (Right reaches it, it has a ring).
- Artist Popular tracks and Search songs now have like and ⋯ and the long press on every device.
- Phones: nothing changes except search songs and popular tracks gaining like and ⋯ (the trailing play icon in search became the actions).

Pinned by TvTrackRowKeysTest (the key rules plus a source check that each of the four rows wires the rule).

## Liked songs, once
Every page with hearts fetched /playlists and the whole Liked Songs playlist again (search even for a video search). The shell now keeps one liked-songs state per profile (LocalSharedLikedTracks): it loads the first time a heart is drawn, a like updates it everywhere (now playing included), a profile switch starts a fresh one.

## Blank album page
CinemaAlbumDetailScreen showed a bare spinner until `/api/library/v2/albums/<id>?resolve=1` answered (21 s on a disk-bound server tonight; the query itself is 7 ms warm). `PlayerDestination.AlbumDetail` now carries an `AlbumSeed` (title, artist, art, year, song count) from the card that opened it: Home's Recently Added Music (tv and phone), the music library album grids and lists, For You's most played albums, the artist page's discography rails and Fans also like, an album's You might also like, search's album shelf and top result. The cover is the page's own (`albumCoverUrl`), and the title/count read as the loaded page does ("Untitled album", "N tracks"), so nothing swaps when it fills. The page draws that at once with a pulsing song list, then fills. Same for the artist page (`ArtistSeed`: name + picture) from the artists grid, search's artists and top result, an album's Artist button and artist-name links, Fans also like. Pages opened from a deep link or a notification still show the spinner (no card to seed from).

## Not done
- Queue edit rows, TV now playing up next: no like/⋯ (not asked; up next rows play on OK).
- Playlist and mix pages: still a spinner until loaded (no seed yet).
- Album/artist pages opened from a notification, a deep link, a pasted link, the context menu's "Go to album/artist", or a song's parent album (Home's continue-listening track): no card data at hand, still the spinner.
- No Compose UI test infrastructure (Robolectric) in the app: the focus rules are tested through the pure decisions the real modifiers call (TvTrackRowKeys, trackRowPaint, DpadFocusLook), not by driving a composed tree.
- Not checked on a Shield this round (Boulder is using them).
