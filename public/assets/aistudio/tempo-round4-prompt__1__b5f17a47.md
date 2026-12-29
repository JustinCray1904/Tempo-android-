# Task: Tempo fixes, round 4

`screenshots/` is for reference only; don't ship it. Don't change things not listed here.

## Rules
- Show a short plan, then one phase at a time: commit, list changed files, stop for testing.
- Check causes in the code and measure on a release build before and after. Report real numbers.
- Every change must stay responsive on small and large phones, tablets, landscape and large fonts.

# Phase 1: Freezes and slow start
1. Switching songs freezes the app for seconds. Fix this likely cause first, after confirming it with a trace: `Track.toMediaItem()` in `TempoPlaybackService.kt` puts `artworkData` (the 512px default PNG, or a fetched cover) into every item, and `setMediaItems` loads about 900 of them. Media3 copies those bytes and the media session may decode them per queue item.
   - Queue items carry only an `artworkUri`: write the default artwork to one file and reuse its content URI, readable by the system notification. Save fetched covers as files too.
   - Only the current item may carry `artworkData`, if the lock screen still needs it.
   - Check `enrichMediaMetadata` for the same problem. Keep lock screen and notification art working.
   - Then profile a list tap and Next with 900 songs, crossfade off and on, and fix whatever else blocks the main thread.
2. Cold start is slow. Show the saved library first, then scan and analyse in the background.
3. Audio scan is much slower than video scan (about 1300 videos). `scanDeviceAudio()` opens album art or runs `MediaMetadataRetriever` for every song before returning anything. Return the MediaStore list first, fill covers in the background, and remember songs that have none so they aren't reopened on every scan.

# Phase 2: Now Playing
1. The cover and visualizer became far too small (`01`). On a phone in portrait, the cover should be about 55% of screen width and the visualizer's longest bars should reach about 78%. Scale down only when height really requires it.
2. Add clear space between the playback controls and the bottom dock, about 28dp.
3. Add a Settings switch to turn the Now Playing visualizer off. When off, stop its analysis of the live audio and its drawing, and center the cover.
4. Cover colours and the moving blobs don't show in Dark. Show them in Dark, Light and Glass. Clean theme has none.

# Phase 3: Video controls
Use the old play, pause, previous and next icons in the video player and video mini player.

# Phase 4: Mini player closing
Opening is fine; keep it. Closing is wrong. Make it the exact reverse of opening, following the finger, with no jump, flash or overlap at the end. Test swipe down, close button and Back.

# Phase 5: Albums and artists as drawers
Tapping an album or artist opens a bottom drawer over the library, not a new page. It opens at about 60% height, drags up to full screen, drags down to close, and scrolls its songs when expanded. Keep the cover, actions, Play and Shuffle. Solid background in every theme. Mini player stays usable. Playlists stay as full pages.

# Phase 6: Smaller buttons
Make Play, Shuffle, DJ, Sort and Filter slightly smaller (`03`), about 10% less height, keeping 44dp touch targets.

# Phase 7: Most Played and Recently Played
1. `playTracks()` doesn't record the outgoing song when another is picked. Record it once, before the queue changes. Restoring after video or restart must not count.
2. Two slim buttons side by side under the Songs/Albums/Artists tabs, as in `04`: small cover, label, song title. No play button on them. They scroll away with the list and hide while searching.
3. Most Played: songs with at least 5 plays (a play is at least 45% listened), top 50 with play counts. Recently Played: songs heard at least 15%, newest first, no duplicates, last 100.
4. Each button appears independently; one alone takes the full width.
5. Tapping opens a full page like a playlist page, with cover, count, Play, Shuffle and the song list.
6. Remove the old big Most Played card. Keep existing play counts.
7. Test picking another song at 10%, 50% and 90%, 4 versus 5 plays, and recent ordering.

# Final report
Each item: done or not, evidence, and how I test it.
