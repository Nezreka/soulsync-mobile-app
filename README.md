# SoulSync Mobile App (`soulsync-mobile-app`)

Native phone, tablet and TV client for **SoulSync**: a full **1:1 port of SoulSync `/player`** for Android phones, tablets, Android TV, the Nvidia Shield and Amazon Fire TV, paired securely to your home server via **SoulSync Connect** (`DESIGN-CONNECT v0`, Option B).

Stream **Movies, TV Shows, YouTube, Music, Podcasts, Audiobooks, Home videos, the Live Guide and Games** straight from your home SoulSync server with zero cloud media relay. The newest version is on the [Releases](https://github.com/Nezreka/soulsync-mobile-app/releases) page.

---

## Install

1. Download the latest APK from [Releases](https://github.com/Nezreka/soulsync-mobile-app/releases/latest) (`SoulSync-Player-1.0.0.apk`).
2. On your phone, tablet or Android TV, allow installs from your browser or file manager, then open the APK.
3. In SoulSync, open **Settings → Devices → Add a device**, then scan the QR code with your phone's camera (it opens the app with the code filled in), or type the code into the app.

Needs Android 8.0 or newer and a SoulSync server on 3.7.0 or newer (3.7.4 for games, the server-built guide, hero previews and card art). On an Android TV or Shield, sideload it with a file manager or `adb install`.

**Fire TV:** needs Fire OS 7 or newer (Settings > My Fire TV > About). Turn on installs from unknown apps in My Fire TV > Developer options, then open the APK with a downloader app or use `adb install`. Fire OS 5 and 6 are too old, and the newer sticks that run Vega OS instead of Fire OS can't install Android apps at all.

Every release is signed with the same key, so a new APK installs over the old one and keeps your pairing, downloads and settings. No need to uninstall first.

---

## How SoulSync Connect Works

![How SoulSync Connect Works](docs/soulsync-connect-architecture.jpg)

1. **Your SoulSync server connects out:** SoulSync holds open a lightweight outbound WebSocket to `connect.ssync.net`, so no port forwarding is required for pairing.
2. **Generate a pairing code:** In SoulSync, open **Settings → Devices → Add a device**. SoulSync generates a one-time 16-character pairing code and registers only its `SHA-256` hash (`code_hash`) with the blind relay.
3. **Enter the code in the app:** The app sends `code_hash` + an ephemeral X25519 public key (`POST /v1/lookup`). Your home server replies with an **RFC 9180 HPKE-encrypted** envelope containing its LAN/WAN addresses and TLS certificate fingerprint. The relay cannot read inside it.
4. **Verify fingerprint & pick a profile:** You confirm the 12-character server fingerprint shown on both screens once, pick your SoulSync profile, and the app pins your server's leaf TLS certificate + device token in **Android Keystore (`AES-256-GCM`)**.
5. **100% direct streaming:** From that point on, all browsing, cover art, metadata, and HLS/direct media streaming go **directly between your phone and your home SoulSync server** (LAN-first with automatic WAN failover). A `connect.ssync.net` outage never interrupts playback.

### Remote access certificates

Home pairing works right away, and so does the app away from home. Until your server has its public certificate it serves a local one it made itself. The app is fine with that: it never trusts a certificate because a CA signed it, it pins exactly the one your server's signed answer names, and keeps trusting that key when the public certificate shows up.

A browser away from home needs two things: **Require sign-in** turned on in Settings > Security (without it SoulSync turns browsers away on that port), and the public certificate from Let's Encrypt (until then the browser shows a certificate warning). Settings > Devices says which one is missing. Casting to a Chromecast uses your home address until the public certificate is there.

Every SoulSync server gets its name under the shared ssync.net, so they share one Let's Encrypt allowance for new certificates. That allowance is several thousand a week now, so a new server gets its certificate in a few minutes. If a limit is ever hit, SoulSync waits it out by itself and Settings > Devices says how long. Renewals don't count against it, so once a server has its certificate it keeps it.

Later each server will count on its own, once ssync.net is on the Public Suffix List: [publicsuffix/list#3703](https://github.com/publicsuffix/list/pull/3703).

---

## Features (1:1 SoulSync `/player`)

- **Premier Ink-Glass UI:** Full-bleed hero carousel, Netflix-style cover rails, Top 10 ranked badges, glassmorphic navigation (adaptive left sidebar on tablets/landscape/TV, bottom nav on phones), and official SoulSync branding.
- **Hero previews on the TV home:** rest on a title and a muted clip plays in the art: the 30 seconds before where you stopped, **Previously** (the end of the last episode you watched), or the trailer. Downloaded YouTube videos get one too, and a Continue Watching title the TV can't play as it is gets a small converted clip from the server.
- **Pictures made for each card:** Continue Watching shows the episode's own still, a movie its backdrop, live TV the episode on now, and a poster that's the only picture shows whole over a blur of itself instead of cropped. Captions sit over the picture: the show above the episode.
- **Customizable Home Dashboard:** Show/hide, reorder, and sync your Home rails directly with SoulSync's web `/player` shared layout.
- **Movies & TV Shows:** Library browse, detail sheets, seasons & episodes, cast & crew (`Person Detail`), personal Notes, Extras, Watchlist, Watching Now, and full-screen HLS/direct `ExoPlayer` with seek & progress sync.
- **Your language:** films and shows start in it (English until you choose), with subtitles when they aren't spoken in it. A track you pick yourself is kept for that film or show on every device. Settings, Languages & Subtitles.
- **Music & Discover:** Artists, Albums, Tracks, Playlists, Discover mixes, and a full **Audio Now Playing** page with 47 skins (a turntable, a cassette, VU meters...) you can change and share, buttons under the song you pick yourself on a phone, synced Lyrics, Queue management, and playback speed.
- **Listen together:** everyone in the room hears the same song at the same time, each on their own phone. Start one from Now Playing (More, Listen together), and people without an account join by a link or a code. As a **jukebox** one phone or TV plays and everybody else picks the songs.
- **Social:** your friends and what they're playing, their pages in the look they picked, a blend of both your tastes, and a public catalog of playlists to mirror, copy or follow. It's there once the server is connected to MetaSync (SoulSync 3.8.0), on phones and on a TV.
- **Hear:** hold the phone up to a song and it's found in your library, over the lock screen too. The page moves with the room, finds the line that's being sung and can play the song from there.
- **Skins that are the whole player:** a program from 1995, a pocket player with a wheel and a stack of hi-fi, with every button real. All skins work on the TV with a remote (More, Skins), a skin can be shared with everyone on the server, and a phone on its side can be the classic player that takes any Winamp 2 skin.
- **Speakers:** Sonos and DLNA speakers on the same Wi-Fi are in the cast sheet, with the equalizer, effects and fades. A song can go straight to a USB DAC at its own rate (Android 14 and a DAC that can do it, the switch is on the equalizer page).
- **Folders, genres and labels:** the music library the way it lies on the disk, and a page for every genre, mood and label.
- **Music that goes on:** **Start radio** from a song, an album, an artist or a playlist, and it never runs out. When your own queue ends, songs like the last ones follow (Settings: Keep the music going), and Shuffle goes through the whole library, not the page that was loaded, with no song twice until all had their turn. It happens in the playback service, so also with the screen off and in the car. **Sonic adventure** shows the way from one song to another before it plays, in the length you like, or another way there.
- **DJ:** a button in the player that picks what plays next from your library, by how the songs sound, switched while the music plays. **Bridge** puts a song between every two that leads from one to the next, **Sound-alikes** follows each song with the one most like it, **Two in a row** gives every artist a second song, **Same mood**, **Same artist** and **Same years** stay where you are while your queue waits, **Surprise me** takes something else each time. Its songs carry headphones in your queue, and one you move or bring back is yours. It goes on with the screen off and is still on after a restart. On a TV it's in the music player under **More**. It needs a server that has the DJ.
- **AutoMix:** the same three modes as the web player (Settings, Music & home). **Smart Fades** skip the silence and the long quiet endings and blend for your crossfade time. **Beat mix** really mixes: your server lays the next song's beats and bars on this one's, the bass changes hands halfway, and then it eases back to the new song's own tempo. The server makes that piece while the song still plays and the app puts it between the two without a gap, on the phone, on a TV and with the screen off. Songs your server hasn't listened to yet crossfade as usual, albums play straight through, and a song you fall asleep to (**End of this song**) plays to its end. It needs a server that can mix.
- **Volume levelling:** songs play at one loudness, so nobody reaches for the volume. It's the same setting as in the web player, saved to your profile (Settings, Playback & profile): Off, Track, Album or Smart, with a target loudness, a pre-amp and clipping protection. Each song has its own level from its first sample to its last, also through a crossfade or a DJ mix, and downloads keep theirs offline.
- **Music quality:** the original file, or 320, 256 or 128 kbps, one choice for Wi-Fi and one for mobile data (Settings, Music & home). Your server makes the smaller copy once and keeps it. A song that's already on the phone is played as it is, and one that's playing never changes in the middle. Needs a SoulSync server that offers the sizes.
- **The queue is yours to change:** on a phone, drag a song by its handle, swipe it to the left to take it out, or open its menu for **Play next** and **Remove**. Each change can be undone. On a TV, hold OK on a song (or press the menu key) for **Play next**, **Move up**, **Move down** and **Remove**. **Order by sound** puts the songs to come in an order where each one fits the one before, and **Clear what's next** takes them out. While the music plays on a Chromecast, the queue stays the way it was sent.
- **Playlists your way:** Liked Songs, the ones you pinned, then your own order (hold a playlist: Pin to the top, Move earlier, Move later), the same as in the web player. Smart playlists stand with yours, a mirrored one its service took away says so, and SoulSync's own mixes have their shelves. Where your server lets the device do it, songs that aren't in your library are found and played when their turn comes, some as a 30 second clip, and **Don't learn my taste from this** keeps a song, artist, playlist or mix out of your recommendations.
- **Playlists on the phone:** make one, sort it (by sound too), find a song in it, drag songs around and swipe one out. Under your own stand songs that would fit, and why.
- **The music goes on:** when the phone leaves the home Wi-Fi the player finds the server's other address by itself, and after closing the app the last queue is there, also for the play button on your headphones.
- **YouTube, Podcasts & Audiobooks:** Full library browsing, episode/chapter playback, watchlist management, and resume progress.
- **Live Guide (EPG):** Channel lineup, now-playing schedule, reminders, a Favorite channels row on Home, and live TV. On a 3.7.4 server the guide comes ready scheduled from the server, the same as the web guide to the minute, instead of being built on the device; an older server still gets it built here.
- **Games:** browse your SoulSync games library and play from the server: the game runs on SoulSync and streams to the app, with a Bluetooth or wired controller, Instant Resume, co-op (a second controller is player 2, up to four on one screen, and friends join a running game from theirs), handoff between screens, and watching someone else's game from Watching now. A connection that drops comes back by itself with the last picture up, and the game waits while you're out of the app. PS3, Xbox and Xbox 360 get their own pads.
- **The touch pad:** on a phone, on-screen controls laid out like that console's pad, planned for the window the game really has: a phone either way up, a fold's narrow cover screen, its near-square inner one, half open on a table (the picture above the hinge, the pad below) or held like a book (nothing on the hinge). Buttons never go under 48 dp, the camera cutout and gesture strip stay clear, and every phone turns the game with you unless you pick **Keep the game sideways**.
- **Android TV / D-Pad Ready:** A TV home built for a remote, focusable cards everywhere, a top-right mini player, and a Leanback-compatible manifest.
- **Fire TV:** Alexa's play and pause, the remote's Menu button (an item's menu, the player's panel, a game's menu), surround sound matched to what the TV or soundbar takes, and the video decoder handed back when you press Home.
- **Pages you arrange:** Movies, TV, Music and YouTube draw their rows from the same per-profile layouts as the web player: reorder, hide, restyle, and switch on extra rows. Changes made in a browser show up in the app.
- **Libraries:** The server's own libraries (4K, Kids, Anime and so on) get their own pages in the sidebar, and a library hidden from a profile stays hidden in the app.
- **Title logos:** Movie and show pages draw the title's logo, with the title as text when there is none.
- **Downloads (phones and tablets):** pick Original, High, Phone or Small with real sizes; download a whole season, show, album, artist, playlist, audiobook or podcast. Downloads keep going with the app closed (pause, resume, retry, reorder), with Wi-Fi only and a storage limit. Smart downloads keep the next episodes ready, delete what's watched and keep a playlist in step. Offline, the app plays what's downloaded and sends your progress when it's back. Manage any of your devices' downloads from the app or the web player. The TV app sends things to a phone instead.
- **A home that knows your libraries:** add "Recently added in" and "Continue in" rows for any library, see each film once with a 4K chip when you have a 4K copy, and an "On this day" row of your home videos.
- **Notifications:** new episodes of shows you're watching, well-reviewed films, your requests, watchlist titles arriving, season premieres, watch party invites and more, each switchable per profile, with quiet hours and a daily digest. Phones get system notifications; the TV shows a bell.
- **Home videos:** your own clips as a library: On this day, folders as albums, a month-by-month timeline, search, and editing of name, date and picture. Phones get album downloads; the TV gets rows built for the remote with a month jump list.
- **Back to the page when it ends:** a video with nothing after it goes back to its page after 10 seconds (an episode to its show on that season and episode, a movie to its page, a YouTube video to its channel), with a "Back to ... in N" countdown over the player. Any button or touch keeps it on the end screen; something queued plays as before.
- **Soul City screensaver:** the server's scenes after a quiet while (Settings: Screensaver; a TV defaults to 5 minutes, a phone to off), never over a video or a game, with their own sound unless music is playing. Soul City is drawn natively from the same art pack the Roku app draws (the server's `/static/screensaver/roku/`), so it runs at the TV's full frame rate and looks the same on both; the other scenes, and a server without the pack, use the server's own page. Any key or a tap wakes the app.
- **Play on another screen:** from the cast sheet a phone sees your SoulSync TVs, hands over what it's playing at the same spot, and drives the TV (play, pause, seek, skip, stop).
- **Watched or unwatched at every level:** a film, episode, season, show, YouTube video or channel, audiobook, podcast and home video, from the card menus. Either way it starts from the beginning next time.
- **Volume from 0 to 150%:** in Audio & Subs for video, under More or EQ for music, each with its own. At 100% Dolby and DTS go to the receiver untouched; at any other volume the device decodes them, or the server converts just the sound.
- **Even sound and Clear voices:** for films that are too quiet and then too loud. Even sound holds loud scenes down and brings quiet ones up while you watch (On, or Night for when people sleep), live TV too. Clear voices lifts speech over music and effects. Both are in Audio & Subs and in Settings, and kept on this screen. Even sound is on by itself, but leaves the Dolby and DTS of a receiver and Dolby Atmos alone until you pick On or Night yourself: then they're unpacked, so no Atmos. Clear voices is off until you switch it on. Level video loudness, saved to your profile, plays films as loud as each other.
- **Quality badges:** resolution, HDR, sound and direct or converted, with the player controls.
- **Sides that are off stay off:** when the server turns a side off for everyone (Music, Movies & TV, Audiobooks, Podcasts, Games), its tabs and rows leave the app too.
- **Android Auto:** the whole music library, playlists, radios, moods, downloads, audiobooks and podcasts, by voice too.
- **Android extras:** a Quick Settings tile, and Now Playing and Continue Watching home screen widgets.
- **Casting:** Chromecast plays anything, with files the TV can't decode converted on the server.
- **Admin stops and messages:** When an admin stops a stream from SoulSync's Server Activity, the app stops and shows their message; a message on its own shows without stopping.

---

## Repository Layout

- [`android/`](android/): Native Android & Android TV client (Kotlin, Jetpack Compose, Material 3, AndroidX Media3 `ExoPlayer` + `MediaSessionService`, `minSdk = 26`, `compileSdk = 35`).
- [`ios/`](ios/): Placeholder for the future native Swift/SwiftUI iOS client built against the same Connect protocol and conformance vectors.
- [`spec/`](spec/): Shared SoulSync Connect protocol reference and `conformance-vectors.json`.
- [`docs/`](docs/): Architecture diagrams and documentation.

---

## Android Module Structure

| Module | Type | Responsibility |
| :--- | :--- | :--- |
| `:core:connect` | Pure Kotlin/JVM | `PairingCode`, `ServerIdentity`, `IpLabelCodec`, RFC 9180 Base Mode `RawRfc9180Hpke`, Option B `RendezvousAnswerVerifier`, `RendezvousClient`, 100% `ConformanceVectorsTest` |
| `:core:storage` | Android Library | `PairedServerRecord` + `KeystoreServerVault` (`AndroidKeyStore` AES-256-GCM encrypted atomic file) |
| `:core:network` | Android Library | `CertPinningOkHttp` (leaf cert SHA-256 pin + Bearer token), `CandidateAddressRacer` (LAN-first), `AdmitClient` (`app = "player"`) |
| `:core:player` | Android Library | `PlayerApiClient`, `MusicApiClient`, `PlayerArtwork`, `PlayerModels`, `SoulSyncPlaybackService` (Media3 `ExoPlayer` + HLS + cert-pinned `OkHttpDataSource`) |
| `:feature:pairing` | Android Library | SoulSync ink-glass theme, pairing code flow, 12-char fingerprint verify card, profile picker, `DpadFocusable` |
| `:app` | Android App | `staging` & `prod` flavors, `PlayerShell`, `HomeScreen` + `HomeEditorSheet`, `MoviesAndTvScreens`, `MusicScreens`, `YouTubePodcastAudiobookScreens`, `GuideWatchlistWatchingScreens`, `VideoPlayerOverlay`, `AudioNowPlayingSheet`, `games/` (`GameStream`, `TouchPad`, `PadPlan`), `player/city/` (native Soul City) |

---

## Security & Architectural Boundaries

- **Zero cloud playback dependency:** All media, artwork, and API calls after pairing go directly to the user's SoulSync server over certificate-pinned HTTPS.
- **No MetaSync / SIN calls:** This repository never calls `metasync.ssync.net`, SIN, or bundles any server-side code.
- **Zero raw code leakage:** Raw pairing codes travel only `user → app` and `app → SoulSync` over the direct cert-pinned channel. `connect.ssync.net` sees only `code_hash` and an ephemeral public key.
- **Playback-scoped device tokens:** Paired apps receive a `KIND_PLAYER` device token scoped to playback, browse, and artwork endpoints. They never reach SoulSync's admin settings, downloads, or user management.
- **Player admin actions on admin profiles:** When the app is signed into an admin profile, it can also manage the player's own server-wide options: the retro commercials settings and cache, and triaging reported media issues (resolve, dismiss, reopen, delete). Members only see and delete their own issue reports.
- **Secret hygiene:** `lookup_id`, raw pairing codes, and `device_token` are redacted from logs/`toString()` and encrypted at rest in Android Keystore.

---

## Build & Test (Android)

Requires **JDK 17** and **Android SDK (API 35)**.

```bash
cd android

# Run pure-JVM Connect crypto & conformance vector tests
./gradlew :core:connect:test

# Run all unit tests
./gradlew testDebugUnitTest

# Build APKs
./gradlew :app:assembleStagingDebug   # targets https://soulsync-connect-staging.fly.dev
./gradlew :app:assembleProdDebug      # targets https://connect.ssync.net
```

Releases are built by `.github/workflows/release-apk.yml`, signed with the release key from the repository secrets.

### Build Flavors
- **`prod`** (`connect.ssync.net`): the flavor every release is built from.
- **`staging`** (`soulsync-connect-staging.fly.dev`): staging flavor for end-to-end testing against Muse's staging rendezvous service.
