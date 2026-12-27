# Task: Fix problems in the current Tempo build

`screenshots/` shows each problem (files marked GOOD are how it should be). `reference/` holds the waveform code from my PC app (C#). Both are references only; don't compile or ship them.

## Rules
- Show a short plan and wait for approval. One phase at a time: commit, list changed files, stop so I can test.
- Find the cause in the code before fixing. Don't guess.
- Test every UI fix in all themes, portrait and landscape. Show screenshots if you can run the app; otherwise say you couldn't.
- Don't change things not listed here.

# Phase 1: Waveform
It loads much slower than on my PC (`15`). Confirm each cause first, and log the time to first bar and to full waveform, before and after.
1. The waveform only appears after the whole single-pass analysis. Generate it in its own lightweight decode (peaks only). Publish partial results about 15 times, as `reference/WaveformLoader.cs` does, and draw them as they arrive.
2. Run the current song's waveform at normal or slightly reduced priority, not `THREAD_PRIORITY_BACKGROUND`. It must never cause audio dropouts.
3. In `TempoIntelligenceStore.prioritizeTracks()`, the cancel check reads `priorityScanJob`, which already points to the new job. Capture each job's own cancellation state. The current song must never wait behind stale or library work.
4. Cache the waveform for every song in the background with WorkManager, waveform only, including while music plays, at low priority with one decoder. Current and next song first. Resume after restarts, skip cached songs, pause on low battery or overheating, and show progress in Settings with an on/off switch.
5. Add tests for stale job cancellation, partial updates and skipping cached songs.

# Phase 2: Lock screen and notification
1. Songs without a cover look bare (`01`). Supply a default artwork image (the music note) to the media session, and send fetched covers there too.
2. Show the seek bar with elapsed time and length, like Samsung Music.

# Phase 3: Restore Now Playing
Make Now Playing look as it did before (`11`), compared with now (`10`): glass play button, bordered bottom dock, seek thumb, clear white icons and text. Keep the new icons on this screen, except the playback controls (shuffle, previous, play/pause, next, repeat), which go back to the previous ones. Keep the new waveform option and cover-based colours. Don't bring back the octagon shadow.

# Phase 4: Contrast and shapes
1. Text and icons must adapt to the background they sit on, in every theme: header label and icons, mod name such as "Daycore", artist, times (`13`). At least 4.5:1 for text and 3:1 for icons. Add tests with very light, very dark and strongly coloured covers.
2. The highlighted current song's title is nearly invisible (`05`, `07`).
3. Only the Now Playing cover is round. Mini player, album, artist, playlist and list covers are rounded squares (`07`, `08`, `09`).

# Phase 5: Glass theme
1. Album, artist and playlist pages show the library through them and Shuffle is unreadable (`04`, `09`). Give the page a solid enough background that nothing behind shows, and readable buttons.
2. The mini player and tab bar don't match the joined shape used in the light theme (`08`). Use the same shape and spacing in glass material (`07`), with no list text showing through the mini player.

# Phase 6: Landscape and mini players
1. Keep the side rail, and run it the full height.
2. Dock the mini player to the bottom edge like VLC (`03`), not floating (`02`, `05`). Lists must end above it.
3. Album, artist and playlist pages (`04`): two panes, with cover and buttons on the left and songs on the right.
4. Drawers (`06`): one surface only; remove the extra frame and bar around the top.
5. Video mini player (`14`): smaller buttons, and give the title room (two lines or a scrolling title).

# Phase 7: Mini player open and close
It looks weird: the full Now Playing screen only fades in (`alpha = expandProgress` in `NowPlayingOverlay.kt`) while a flying copy of the cover moves over it, so both screens show through each other.
1. Slide the whole Now Playing screen up from the mini player with a solid background, and back down on close. It follows my finger, and a fling finishes it.
2. Fade the mini player's content out early and the Now Playing controls in late, so the two never overlap visibly.
3. The flying cover morphs from the mini player's rounded square to the Now Playing circle, and hands over to the real cover and visualizer without a jump. Today it is a circle all the way.
4. About 300 ms with no bounce. Test tapping, dragging, reversing halfway, Back, performance mode and reduced motion.

# Final report
A table: each item, done or not, evidence, and how I test it on my phone.
