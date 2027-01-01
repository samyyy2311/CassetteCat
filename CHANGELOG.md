# Changelog

All notable changes to CassetteCat are documented in this file.

## [1.13.2]

### Listening Rooms

* Rooms are encrypted now. Everyone in a room needs 1.13.2 or later, as older versions can't join.

### Languages

* CassetteCat is available in Simplified Chinese and German. It follows your phone's language, and on Android 13 and later you can also choose it in the phone's settings for the app.

### Music servers

* Songs from your server keep playing through a short dropout and carry on once the connection is back.
* The library tells you when a different server answers at your server's address, or when you need to trust its certificate again in Settings.

### Look

* A liked song shows a filled heart, and buttons that are on have a ring, so you can tell them apart in every palette.
* The bars next to the playing song move while it plays and rest when paused, and songs in the queue slide into place.

### Fixes

* The app keeps going when one of its settings files can't be read for a moment.

### Thanks to

* @MyTkme for the Simplified Chinese translation, and Patryk Majka for the German one.
* @Tharun-Kumar-A-01 for reporting that buttons looked the same on and off in the monochrome palette (#217).

## [1.13.1]

### Music servers

* Very large Subsonic and Navidrome libraries load in smaller parts, and a short dropout no longer stops them.
* Your last queue comes back with the phone's songs too when a server is connected.
* A song you have both on the phone and on a server plays once, from the one you started.

### Autoplay

* Similar Songs From, in Settings > Customisation > Playback, keeps Autoplay and Instant Mix to the same source as the song, so music from your phone and your server no longer mixes on its own. Choose Everything to mix them. It shows when you're signed in to a server.

### Your computer and home network

* On Android 17, the app asks for access to nearby devices, which it needs to reach your computer or a server at home.

### Now Playing

* Uses less battery while it's open.
* Plain lyrics fade out above the buttons, and the last lines scroll into view.

### Settings

* Shorter text and more room throughout, with Customisation split into smaller groups.
* The banner asking for music access stays closed once you close it.

### Thanks to

* @woofnrabby for reporting albums that couldn't be loaded from a very large library (#206), and @toast78de for spotting it too.
* @mjproger for reporting that the phone couldn't connect on Android 17 (#208), and @k1yr5 for finding the cause.
* @rockshelter for reporting the music access banner (#209).

## [1.13.0]

### Sound

* The equalizer in Settings has ten bands now, and an Advanced mode with up to 10 filters on a curve you can drag.
* Turn on Separate for Each Output to give the speaker, headphones and each Bluetooth device their own equalizer.

### Now Playing

* Songs and stations without a cover show a record that turns while music plays.
* Add Moving Cover in the Now Playing menu plays a short video or GIF in place of an album's cover.
* Pick a Now Playing Visualizer, and choose the mini player's buttons, in Settings > Customisation > Now Playing & Mini-Player.
* Lyrics light up word by word when the lyrics have the timing.

### Autoplay and queue

* Autoplay adds similar songs when 5 are left, instead of waiting for the queue to end. Songs you add yourself play first.
* Keep Playing When Closed, in Settings > Customisation > Playback, carries on after you swipe the app away.
* Long tracks, such as audiobooks and mixes, pick up where you left off.

### Library

* Albums play in track order. Sort them by year, duration or date added, and sort songs and playlists by duration.
* Songs you add or remove on the phone show up in the library on their own, and keep their likes and playlists when another app moves the file.
* Radio has a list layout.
* Opening a playlist that lists a song twice no longer crashes the app.

### Music servers

* Keep liked, most played and recent server songs on the phone, in Settings > Storage & Cache.
* Server songs show straight away when the app opens, and stay when the server can't be reached.
* Switching servers keeps your likes, playlists and plays for songs found on the new one.
* Songs and covers from newer Jellyfin servers play and load again.

### Your computer

* Update the desktop app to 1.3.0 too. Both screens show the same number when you pair, and Play Next and Add to Queue change the computer's queue.
* Likes sync for server songs too.
* Join a Party in Devices lets you add songs to a computer's party.

### Listening Rooms

* Phones stay closer together, and Sound Timing lines them up by ear.
* Joining asks for the code on the host's phone. Phones on 1.12.0 join with the address and code.

### Backups and history

* Auto Backup in Settings > Backup & Restore saves to a file you choose, on the phone or in cloud storage.
* Compare your Rewind year with a friend's, and see On This Day on Home.
* Save a playlist to ListenBrainz from its menu.
* Likes no longer go to Last.fm, as it only accepts plays from this app now.

### Small phones and fixes

* The app fits small phones properly, and every page lines up. It also turns with the phone.
* Many fixes for playback, the sleep timer, downloads, Android Auto and screen readers.

### Thanks to

* @JusttRando for album sorting (#187), and for reporting Play Next and Add to Queue with a computer (#197).
* @dallas1295 for albums in track order (#187).
* @yuerta for the playlist crash (#151).
* @Majester for finding why songs didn't play from Jellyfin 12 (#169).
* @curious-liberal for server songs that took too long to show (#181), and AC/DC split into two artists (#168).
* @lisvandersteen56 for the Radio list (#175).
* @AhmedHassan8080 for the stuck notification and Keep Playing When Closed (#165).
* @senolfndk for moving covers (#79).
* @philibeur for importing AutoEq files into the equalizer (samyyy2311/CassetteCat-Desktop#117).
* @LarperSirski for the squeezed Library title on small phones (#191).

## [1.12.0]

### First-run setup

* Setup asks where your music is: folders on this phone, a Subsonic or Jellyfin server, or both.
* Choose Nothing from this phone to listen only from a server. It's also in Settings > Scan Folders.
* The theme choice is part of setup, and the wording is plainer.
* The splash screen stays until your settings have loaded, so there's no empty dark frame before the first page.

### Look and feel

* Choose a theme in Settings > Customisation > Look & Feel: System, Midnight, Dark or Light.
* System follows your phone's light and dark mode. Midnight is pitch black, and is the new name for Pure Black.
* Dark has warm grey cards, and Light has cream pages with dark text, matching the computer app.
* A Wallpaper accent takes its colour from your wallpaper, on Android 12 and later.

### Instant Mix

* Start an Instant Mix from a song's menu, or with the button on an album, artist, folder or playlist page.
* It plays songs like the one you started from, and keeps going after the queue runs out. Tap Mix in the Now Playing menu to stop it.
* Songs on a Subsonic server start with the ones your server says sound alike.

### Queue

* On album, artist and playlist pages, swipe a song right to play it next, or left to add it to the end of the queue.

### Playback

* Autoplay picks songs you often play together, and doesn't play the same artist twice in a row.
* Crossfade now fades every song out at its end, with the app open or closed.
* Turn off Pause for Other Apps in Settings > Customisation > Playback to keep music playing over videos and games. Calls still pause it.

### Servers

* Sign in to a Subsonic server with an app key instead of your password, from the Subsonic connect screen.
* Likes sync to your scrobbling accounts on their own.

### Controlling a computer

* Pressing next or previous quickly no longer waits for each song before the next press goes out.

### Fixes

* The song shown no longer gets out of step with the song playing until the app is restarted.
* Autoplay no longer adds songs picked for the previous queue to an album or playlist you just started.
* Music pauses when Bluetooth earbuds or other headphones disconnect, instead of sometimes carrying on through the phone's speaker.

## [1.11.0]

### Rewind

* Play any year or month back as a show: open Listening Record, pick a period on the Rewind tab and tap Play Rewind. Tap the sides or swipe to move between cards, and hold to pause.
* It opens on your minutes counting up, with your top covers and artists running past, then your top songs, artists, albums, highlights, busiest month, the hour you listen most and your genres.
* Share any card, or the whole story as a video made on your phone, from the page at the end.
* Home shows your latest Rewind as a card with its top songs, ready to play or save as a playlist.
* A month's Rewind is ready once you've listened for an hour that month.
* On 31 December, opening the app offers that year's Rewind once.

### Listening Record

* Export every listen as a CSV file, or in ListenBrainz's format, in Settings > Backup & Restore.
* Importing from Apple Music or Spotify can bring their playlists over too. Only the songs in your library are added.
* Listening Record opens much faster on a long history.
* The computer app gets your full listening time from before this phone's history began, so both show the same total.
* Rank songs, artists and albums by minutes listened as well as by plays.
* Pick any dates from the Dates tab at the end of the month row.
* Recently played replaces the History tab, at the end of the Overview.

### Notifications

* Optional notifications for a new Rewind, a weekly recap, finished downloads, guests joining your Listening Room and app updates. Choose them in Settings > Notifications.

### Settings

* Settings is grouped by topic, and each topic opens its own page. Search appears when you pull the page down past the top.
* A new Effects setting in Customisation turns down blur and motion, and Lite is chosen for you on low-memory phones or in battery saver.
* App language has a shortcut in Settings on Android 13 and later.
* About & Legal is easier to read, and links to the new CassetteCat Discord server.

### Look and feel

* Every dialog has the same bordered look as the computer app's.
* Playlist pages open on a large cover with big play and shuffle buttons, like an album's page.
* Last.fm and Libre.fm sign-in has a show-password button.

### Speed and battery

* Playing music uses much less battery while the player is closed: its animations rest until you open it.

### Controlling a computer

* Buttons, seeking and volume reach the computer in the order you press them, and holding a volume key steps the volume.
* Up Next follows the computer's queue as it changes, so tapping a song there plays that song. This needs CassetteCat Desktop 1.1.0.

### Fixes

* After the app is closed mid-song, the saved place shows straight away instead of after pressing play.
* A positive Pre-Amp or ReplayGain no longer crashes playback.
* Unplugging headphones no longer plays a moment out loud before pausing.
* The sleep timer's "wait for the song to finish" works, and the volume comes back after its fade.
* Autoplay no longer starts a paused or restored queue by itself.
* Shuffle from the widget or notification works while the app is closed.
* Restoring a backup keeps smart playlists smart.
* A backup or firmware file that can't be opened shows an error instead of crashing.
* M3U playlists made on Windows find their songs.
* Folder filters stop at the folder's edge, so /Music no longer includes /Music_Podcasts.
* ListenBrainz listens wait and are sent again when the service is busy, instead of being dropped.
* Artists, albums and playlists with % in their names open properly.
* Pairing a computer again after disconnecting works.

### Good to know

* ReplayGain can't go above full volume, so a positive Pre-Amp only cancels out tags that turn songs down. Use the equalizer's Preamp Gain to make songs louder.
* A server certificate you trust from now on works only at that server's address. Ones trusted before keep working.

## [1.10.1]

### Listening Record

* Listening Record opens straight away and shows more: plays, how much of your library you've explored, how often you replay songs, and your listening streak.
* Tap the big counter to switch between hours and minutes.
* This Week shows your top songs so far this week, and When You Listen shows the hours you play music most.
* Rewind sets a year beside the one before, lists the artists you first heard that year, and offers the whole year on one card once it's over.
* Milestones have a page of their own, from 100 minutes up, with bronze to diamond records and milestones for your favourite artists. Find them under Milestones in Listening Record.
* Share the whole record, any top list, your top songs by month, this week or a single milestone, each on its own card.
* Bring in what you played on Spotify, Apple Music, YouTube Music or ListenBrainz. Tap the import button at the top of Listening Record and choose the files they send when you ask for a copy of your data. Importing again adds nothing twice, and history imported on your phone or a paired computer reaches the other.
* Listening Record can sit on the bottom bar. Turn it on in Customisation > Navigation & Bottom Bar > Bottom Bar.
* Deleting your listening record has moved to Settings > Privacy.

### Library

* Like an artist with the heart on their page. Liked artists show under Favourites in the Artists tab.
* Artist pages list the songs you play most, and you can choose an artist's photo yourself with the photo button at the top.
* Album pages number their tracks, show what the album is about straight after the header, and list more albums by the same artist.

### Servers and offline

* Add an away address for your server, used by itself when the home address doesn't answer. Find it where you connect your server.
* Choose stream quality separately for Wi-Fi and mobile data in Customisation > Sound.
* Your queue is kept on your Navidrome or Subsonic server, and Home offers to carry on from another device.
* When your server can't be reached, its songs that aren't downloaded are dimmed and skipped until it's back.
* Lyrics from your own Jellyfin or Navidrome server show before searching LRCLIB.

### Now Playing

* The seek bar moves smoothly in every style.
* Swipe-to-skip controls in other apps now work with CassetteCat.

### Lyrics

* Lyrics you pick from LRCLIB or write yourself are kept and never replaced.
* Backing vocals show in smaller type under their line, lighting up word by word as they're sung.

### Scrobbling

* Sync Likes no longer gets stuck, and only sends loves each account doesn't already have.
* Sync Likes says when everything is synced.

### Other

* Search Settings by name from the top of Settings.
* Restoring a backup keeps the plays, imports and playlists you've added since it was made.
* Updates show what's new in a sheet, grouped like Settings.

## [1.10.0]

### Now Playing

* New Click Wheel player style. Find it in Customisation > Now Playing & Mini-Player > Player Style.
* Four seek bar styles: Fader, Line, Wavy and Waveform. Find them in Customisation > Now Playing & Mini-Player > Seek Bar.
* Lyrics, covers and the seek bar change smoothly from one song to the next.

### Queue

* Removed a song from Up Next by mistake? Tap Undo to put it back.

### Lyrics

* Lyrics saved inside M4A files now show, and timed ones follow the song.
* Find Songs by Their Lyrics can also download over mobile data. Turn on Use Mobile Data Too.

### Scrobbling

* Songs you like are now loved on Last.fm, Libre.fm and ListenBrainz too.
* Sync Likes, in Settings > Scrobbling, sends each account the loves it's missing and takes back loves for songs you no longer like.
* Scrobbles and loves made offline are kept and sent once you're back online. Scrobbles also reach accounts you connect later, and Sync Likes sends them your loves.

### Playback

* Songs play straight into the next one with no pause, so the Gapless Playback setting is gone.
* Reopening the app after swiping it away carries on with whatever is playing.

### Servers and offline

* Jellyfin songs in any format play. The server converts the ones your phone can't.
* Home servers connect without typing http://.
* Offline Blackout Mode blocks every connection outside your home network, and the lyrics screen tells you when it stopped a search.

### Other

* CassetteCat shows up under Open with for audio files.

### Fixes

* The pause button no longer flicks back while the music fades out.
* The bars between lyric lines pulse evenly on every song.

## [1.9.1]

* Search finds songs by a line from their lyrics. Turn on Find Songs by Their Lyrics in Customisation > Lyrics to download lyrics for your library over Wi-Fi, so search has them to look through.
* Choose which tabs sit on the bottom bar and in what order, in Customisation > Navigation > Bottom Bar. Library and Settings always stay.
* Customisation is grouped by what each setting changes: Look & Feel, Navigation, Home Feed, Now Playing & Mini-Player, Gestures, Sound, Playback and Lyrics.
* Synced lyrics follow the song more smoothly. Each word lights up as it's sung, and the list glides from line to line.
* Bold text across the app now looks bold.
* Back closes things in the order you opened them, on every page.
* Home, Library and Search open faster, and covers no longer flash an empty record while they load.
* Drive Mode turns to landscape when your phone does.
* Listens fetched again from your computer are no longer counted twice.
* The volume limit turns all playback down instead of capping the slider.
* All of the app's text can now be translated.

## [1.9.0]

* Fix Tags checks your whole library with MusicBrainz in the background and lists the titles, artists, albums and years it would correct. Nothing changes until you review the list and tap Apply, and Revert to Original Tags still undoes it.
* Fill from MusicBrainz in the tag editor looks up one song and fills in its details for you to check before saving.
* Disconnect from the computer, so the phone and the computer each play their own music. They stay paired, and picking the computer again connects them.
* Listening Room guests stay in step with the host, even when the host changes playback speed.
* Scrobbling settings say why ListenBrainz refused your listens, such as an email address that isn't verified yet.
* Storage has moved out of Customization into the main Settings list.
* In External Services, Cover Art Archive is now called MusicBrainz, since it also looks up song details.

## [1.8.0]

* Browse your computer's music from the phone and play it there or stream it here.
* While you control the computer, songs you pick play on it. It shows up by name in your media controls, and its volume follows your phone's.
* The computer shows what your phone is playing, with the cover and progress, and can take over or control it. Music plays on one device at a time.
* One Listening Record with your computer: your whole history is shared, both rank songs the same way, songs you skip still add listening time, and a Sync button in Stats brings them together.
* Last.fm scrobbling, alongside ListenBrainz and Libre.fm.
* Skip Silence skips long quiet stretches, such as pauses in live recordings and podcasts.
* A shorter setup: restore a backup first, then choose your folders, your Listening Record and how the app looks. Scrobbling is connected later in Settings.
* A redesigned home screen widget that keeps showing your last song after a restart.
* Your phone finds the computer again as soon as your Wi-Fi changes.
* Lossless audio is called Lossless rather than Lossless Uncompressed.

## [1.7.7]

* Pair with your computer by tapping it and clicking Allow there, with no code to type. Nearby computers also show up in the player's devices button, so you can connect from there.
* Your phone finds the computer again when it gets a new address on your Wi-Fi, without pairing again.
* Likes stay in sync with your computer in both directions, and playlists can be sent to it or copied from it.
* One Listening Record across both: songs you play on your phone show up on the computer, and the computer's listening counts in your phone's Stats.
* Stats now shows top genres, recent listens, your busiest month and your first listen. Plays count once 90% of a song has been heard, like the desktop app.
* Play Next on Computer from any song's menu, and the computer can send songs to play next on your phone.
* Backs up to your computer once a day, and you can restore from it in Backup & Restore.
* Find duplicate songs in Settings, under Storage & Cache, and delete the extra copies.
* Play and pause fade in and out from the app, notification, lock screen and headphones.
* Fixed the notification's shuffle button showing the wrong state, likes from the notification not showing up right away, the notification heart for radio stations, and a glitchy back gesture.

## [1.7.6]

* Your computer shows up in Android's own output switcher, next to This phone and Bluetooth. Pick it there to move your music to the computer, and set its volume from the same place.
* Control your computer from the notification, lock screen, headphone buttons and volume keys while your phone is playing on it.
* Pairing checks the code before connecting, accepts the whole address pasted from the computer, and asks for the new code when the computer's code changes.
* The computer no longer drops out of the notification when Wi-Fi naps for a moment.
* Uses less battery in the background: fewer check-ins with the computer and no waveform analysis while the lyrics screen is closed.
* Fixed a crash on launch when the computer was selected.

## [1.7.5]

* Control CassetteCat on your computer from your phone. Pick it from the devices button and the same Now Playing screen, queue and lyrics work for the computer. Your song, queue and position move with you when you switch, and the computer can pause, skip or take over what your phone is playing. Computers on your Wi-Fi are found without typing an address.
* Edit tags for several songs at once from the library selection bar. Only the fields you change are saved.
* The song that's playing is highlighted in every list.
* Radio: HLS stations play, switching stations works again, stations load on mobile data, and a station no longer counts as a play, scrobbles, or replaces the queue restored on launch.
* Smoother lyrics: the word highlight no longer stutters, centered lines stay in place, the first line leads during the intro, and interlude dots fold away once the break ends.
* New releases are offered once when the app starts, at most once a day.

## [1.7.4]

* Shuffle now mixes up upcoming songs without interrupting what's playing, and turning it off brings back your original queue order.
* Pull down to refresh anywhere in your library: songs, albums, artists, playlists, liked tracks, and folders.
* Much better radio: skip between stations like normal tracks, tap quick genre pills to find new broadcasts, and easily play or pause from the station cards.
* Polished Now Playing controls, smoother lyrics, and fixed jumping bottom sheets.
* Vinyl record player empty state, fallback artwork, and desktop-style bordered buttons.
* Fixed a crash on the Home screen while music was still loading.

## [1.7.3]

* Smart shuffle now remembers what you skipped and pushes those tracks to the end of the queue so they don't come back right away.
* Online cover search is much more reliable with search fallbacks and support across local and streaming music libraries.
* Big battery and memory tune-ups: reduced background CPU wakeups during playback, lighter accelerometer polling for shake to skip, and leaner image caching.
* The system back button now behaves consistently everywhere, including the player sheet, drive mode, and your chosen start screen.
* Removed full-screen artwork viewer to keep the player fast and focused.
* Lyrics search has a new optional artist field and cleaner result cards to make picking the right match easier.
* Track actions sheet is now split into labeled sections, scrolls past the navigation bar, and highlights active options like Bluetooth, Sleep Timer, and Playback Speed in red.
* Autoplay is smarter about collaborations, related genres, and era when picking what to play next.
* Direct in-app updates: download and install new releases right from Settings without needing to open GitHub in a browser.
* All in-app text is now stored in Android string resources, laying the groundwork for translations.

## [1.7.2]

* Fixed shuffle controls in the notification center and Now Playing screen getting out of sync.
* Improved the active shuffle state so it is clearer without changing the icon style.
* Fixed queue drag-and-drop reordering stopping after the first move.
* Fixed queue order updates not always continuing correctly during playback.

## [1.7.1]

* Choose album covers from your gallery or search for artwork online.
* Filter the library by Local, Subsonic, or Jellyfin and use the updated library and search layouts.
* Improved Jellyfin album grouping and artist metadata fallbacks.
* Added cat illustrations to empty screens and a small surprise in Credits.
* Adjusted artwork caching to release large images when the app is hidden while keeping thumbnails handy.
* Removed unused screens and controls and cleaned up comments.

## [1.7.0]

* Fixed playback pausing between songs when autoplay is on.
* Fixed queue not advancing automatically at the end of a track.
* Padded the launcher icon so it stays centered inside circular launcher masks.
* Refreshed the welcome screen with the new app icon.

## [1.6.5] - CassetteCat Player Gets a Control Panel

* Folders now show a parent-folder label, album-art thumbnails, and support custom cover art.
* Added sort and filter options for the songs inside a folder, and you can now delete a song directly from a folder.
* Fixed the back button in Library returning you to the Songs tab instead of whatever tab or folder you were actually browsing.
* Redesigned the multi-select toolbar: the old one broke on longer selection counts, the new one uses clear action chips instead.
* Fixed a crash when tapping Direct Hotspot in CassetteCat Player settings.
* CassetteCat Player now has a real control panel: sync your local songs onto the hardware player's SD card, remote play/pause/skip/volume, browse and manage files on its SD card, rename it or restart it, and update its firmware, including an automatic check against GitHub releases.
* These talk to a wire protocol the app is ready for today; the firmware side is still being built (see docs/device-sync-protocol.md and docs/device-control-protocol.md).

## [1.6.3] - Autoplay Actually Continues Now

* Fixed Autoplay silently failing to continue at the end of your queue instead of picking new songs.
* Fixed Restore from Backup getting interrupted if you tapped Continue during setup too quickly.
* Recently Played now correctly pauses its 30-second timer while a song is paused.

## [1.6.2] - Cleaner Setup & a Skip Bug Squashed

* Reworked the setup flow: cleaner, more consistent screens, and one less step.
* You can now restore a backup right from setup, handy on a reinstall.
* Added pull-to-refresh to Home.
* Added an All Songs section to artist pages.
* Fixed Next/skip going dead at the end of your queue when Autoplay was on.
* Fixed Google Assistant/Gemini not being able to trigger playback in CassetteCat.
* Recently Played no longer counts a song you skipped after a second or two.

## [1.6.1] - Performance & Reliability

### Performance

* Reduced memory usage and smoother scrolling across the library and Now Playing screens.
* Lower memory usage from the equalizer's audio effects.

### Fixes

* Fixed Playlist Suggestions occasionally splitting one genre into separate suggestions when songs were tagged with different capitalization (e.g. "Rock" vs "ROCK").

## [1.6.0] - Drive Mode, Wave to Skip & Reliability Fixes

### Playback

* **Drive Mode**: a stripped, high-contrast full-screen playback view with large touch targets, launches automatically when connected to a car's Bluetooth audio.
* **Wave to Skip**: wave your hand over the top of your phone to skip to the next track.
* **Audio Quality Badge**: Now Playing shows a Lossless/Hi-Res badge with format, bit depth, and sample rate details.
* Fixed playback sometimes stopping early instead of continuing to the next queued song, and next/previous sometimes not following the queue order.
* Shuffle now re-randomizes the upcoming queue every time it's turned on, and restores the original order when turned off.
* Fixed the seek bar visually snapping back after a manual seek; dragging it now feels more responsive.
* Fixed a flip-to-pause edge case leaving the shake and wave-to-skip sensors active while paused.
* Rewritten shake-to-skip detection with fewer false triggers from being in a pocket or bag.

### Library & Lyrics

* **Custom Lyrics Editor**: write and save your own lyrics for a song from Now Playing, and optionally contribute them to LRCLIB.
* Smart Playlists support mutually-exclusive rule groups.
* Higher-quality album art fetching, with cleaner matching for remastered/deluxe edition releases.

### Customization

* Fonts are now fully bundled offline: added VT323 and Monocraft, no longer depends on Google Play Services for downloadable fonts.

### Fixes

* Fixed Equalizer Reset silently re-enabling a disabled equalizer, leaving a stale calibration label, and not appearing for preamp-only adjustments.
* Fixed radio search occasionally showing results for the wrong country after quickly switching filters.
* Radio Browser being fully unreachable now shows a clear retry option instead of an endless "Loading stations…".
* Custom radio stations now require a valid stream URL before saving.
* Fixed a connection error being shown as a raw technical message when a server URL was entered without "https://".
* Fixed nearby Listening Room discovery continuing to run in the background after leaving the sheet.
* Reduced memory usage from playlist cover images.

## [1.5.0] - Gestures, Smart Playlists & Custom Fonts

### Playback

* **Shake to Skip**: Shake your phone to skip to the next track, with adjustable sensitivity.
* **Flip to Pause**: Flip your phone face-down to pause, flip it back up to resume.
* Mini player swipe-to-skip can now be turned off in Settings.

### Library

* **Smart Playlists**: Auto-populated playlists built from rules like Recently Added, Favorites Only, song length, or decade, instead of a manually curated song list.
* **Edit Song Tags**: Override a local song's title, artist, album, or release year from Now Playing, without touching the file on disk.
* Recent searches are now remembered and quickly reselectable.

### Lyrics

* **Manual Lyrics Search**: Search LRCLIB directly and pick a specific match when the automatic lookup finds the wrong song.

### Customization

* **Choose Your Font**: Pick from Space Grotesk, IBM Plex Sans, Outfit, Inter, Plus Jakarta Sans, or Silkscreen for the UI, with a separate font choice for lyrics.
* **Now Playing Backdrop Style**: Choose between AMOLED Pure Black, Ambient Glow, or Liquid Gradient.

## [1.4.5] - Fixes & Reliability

### Fixes

* Fixed shuffle sometimes duplicating songs already in the queue.
* Fixed "Add to Queue" behaving identically to "Play Next" instead of appending to the end of the queue.
* Fixed the back button collapsing the whole Now Playing sheet instead of returning to the Player view from Lyrics/Queue.
* Fixed equalizer presets sometimes applying the wrong preset on devices with an unnamed preset slot.
* Fixed a brief "Connecting…" flash when changing local tracks.
* Fixed a potential resource leak from rapidly tapping "Find Nearby Rooms" in Listening Room.
* Fixed the playback notification's icon.

### Performance

* Smoother scrolling through long song lists and search results.
* Faster equalizer preset loading.

## [1.4.1] - Shortcuts & Playback Polish

### Playback

* Save the current queue as a playlist and start an Instant Mix from Now Playing.
* See the connected Bluetooth audio device and jump directly to Bluetooth settings.

### Library & Streaming

* Refine library views with clearer sorting and filtering controls.
* See Subsonic and Jellyfin library status, song counts, and refresh failures in Settings.

### Launcher

* Added shortcuts for Shuffle All, Play Favorites, and Radio Favorites with distinct icons.

## [1.4.0] - Jellyfin Quick Connect & Playback Fixes

### Streaming

* **Jellyfin Quick Connect**: Sign in without typing a password by approving a code from an already-signed-in client.
* Fixed Jellyfin and Subsonic libraries sometimes failing to load songs.

### Playback

* Fixed a brief pause when skipping to the next track.
* Fixed Autoplay replaying the song that just ended before moving to the next pick, and fixed manually pressing Next at the end of the queue not triggering Autoplay.
* **Volume Limit (Ear Protection)**: optional hard cap on maximum output level, independent of system volume.
* External media button presses (e.g. from a swipe-to-skip widget) now reach the app even when it isn't in the foreground.

### Display

* Now Playing screen supports landscape orientation.
* Fixed the app restarting itself on screen rotation.
* Fixed the bottom navigation bar and Now Playing controls being covered on phones with a taller system navigation bar.

### Fixes

* Fixed a crash on launch affecting devices running Android 13 and below.

## [1.3.1] - Performance & Reliability

### Performance

* Smoother transitions between songs during playback.
* Playlist import (M3U), backup restore, and starting a download no longer briefly freeze the UI.
* Faster song selection when adding songs to a playlist.

### Also

* Home screen icon now supports Android 13+ themed icons.

## [1.3.0] - Internet Radio & Onboarding Fixes

### Radio

* **Internet Radio**: Search and browse tens of thousands of live stations from Radio Browser by name, tag, or country. Favorite stations sync to Android Auto, which also gets a dedicated Radio browse tree and voice search support.

### Stats

* **Rewind**: Export your monthly listening stats as a shareable poster.

### Fixes

* **Onboarding**: Fixed the folder setup step letting you continue with an empty folder selection.
* **Gapless Playback**: Fixed the Gapless Playback setting not working correctly.

## [1.2.0] - Android Auto & Real Hotspot Pairing

### Companion Hardware

* **Real SoftAP Auto-Connect**: On Android 13+, pairing to the player's direct hotspot now associates automatically via `WifiNetworkSpecifier` instead of assuming the user already switched Wi-Fi networks manually. Older devices keep the existing connect-then-scan flow.
* **Disconnect Fixed**: The companion Disconnect button now actually disconnects instead of restarting hotspot discovery.

### Device Integration

* **Android Auto & Automotive OS**: Browse your local library (Liked Songs, Playlists, Albums, Artists, All Songs) and control playback directly from the car.
* **Quick Settings Tile**: Play, pause, and see what's playing without opening the app.

### Polish

* Haptic feedback now fires on every toggle switch throughout Settings, not just the row tap.
* Fixed cramped accent color swatch spacing in Theme customization.

## [1.1.0] - Share Cards & UI Polish

### Share & Social

* **1:1 Share Card Export**: Exported posters for both Song and Lyrics cards now render identically to the in-app preview card.
* **Ultra-HD Resolution**: Exported cards render at 2160 × 2700 with subpixel antialiasing and lossless PNG output.
* **Atmospheric Background Blur**: Upgraded live backdrop shader to generate silk-smooth Gaussian blur directly from current song artwork with dark gradient scrims.
* **Authentic Branding & Icons**: Integrated Lucide quote marks, cassette tape glyphs, Space Grotesk Bold, and IBM Plex Mono fonts directly into the canvas rendering pipeline.
* **Native App Launcher Icons**: Share tray now dynamically queries and displays installed WhatsApp and Instagram launcher icons directly from device `PackageManager`.
* **Now Playing Share Access**: Connected the 3-dots Now Playing menu's Share option directly to the interactive screenshot and lyrics card sheet.

### UI & Credits

* Refreshed Credits screen with official vector logos for Android, Internet Archive, Simple Icons, and GNU GPL v3.0.
* Scaled and balanced share action pill vectors for seamless visual padding.

## [1.0.0] - Initial Release

### Audio & Playback

* High-fidelity audio engine built on AndroidX Media3 (ExoPlayer).
* Hardware-accelerated DSP effects: parametric equalizer, bass boost, and spatial virtualizer.
* Real-time synchronized and plain lyrics via embedded LRC/ID3 tags and LRCLIB.
* Configurable sleep timer and precise playback speed adjustment.

### Cloud & Streaming

* Native Subsonic API integration compatible with Navidrome, Gonic, and Airsonic.
* Jellyfin music library streaming with secure token authentication.
* Offline song downloads with dedicated cache management and background sync.
* User-owned scrobbling support for ListenBrainz and Libre.fm.

### Companion Hardware

* Wireless pairing and sync for standalone ESP32 audio players over direct SoftAP hotspot or local Wi-Fi mDNS.
* Live hardware telemetry: battery level, charging status, SD card capacity, and firmware version.

### Library & User Experience

* Fast local search across songs, artists, and albums with artist portraits.
* Custom playlist creation, cover art customization, and M3U/M3U8 import and export.
* Device-local listening stats: monthly playback time, top artists, and repeat metrics.
* Fine-grained folder scan filters (whitelist and blacklist modes).
* Full JSON backup and restore for playlists, favorites, and user settings.
* Credits and open-source attributions in Settings.

### Privacy & Architecture

* 100% local-first: no tracking, no analytics, and zero Google Play Services dependencies.
* Server passwords encrypted with hardware-backed Android Keystore.
* Free and open-source software licensed under GPL-3.0.
