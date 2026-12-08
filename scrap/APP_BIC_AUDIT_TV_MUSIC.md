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
- a row whose button has focus only tints (white 0.16), so the button's own white ring shows; the row itself still lights white;
- Album page: the Request badge on a missing song is the row's action (Right reaches it, it has a ring).
- Artist Popular tracks and Search songs now have like and ⋯ and the long press on every device.
- Phones: nothing changes except search songs and popular tracks gaining like and ⋯ (the trailing play icon in search became the actions).

Pinned by TvTrackRowKeysTest (the key rules plus a source check that each of the four rows wires the rule).

## Blank album page
CinemaAlbumDetailScreen showed a bare spinner until `/api/library/v2/albums/<id>?resolve=1` answered (21 s on a disk-bound server tonight; the query itself is 7 ms warm). `PlayerDestination.AlbumDetail` now carries an `AlbumSeed` (title, artist, art, year, song count) from the card that opened it: Home's Recently Added Music (tv and phone), the music library album grids and lists, the artist page's discography rails. The page draws that at once with a pulsing song list, then fills. Same for the artist page (`ArtistSeed`: name + picture) from the artists grid and an album's Artist button. Pages opened from a deep link or a notification still show the spinner (no card to seed from).

## Not done
- Queue edit rows, TV now playing up next: no like/⋯ (not asked; up next rows play on OK).
- Playlist pages: still a spinner until loaded (they open from cards that only know a name; a seed there is the next small step).
