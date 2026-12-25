# Task: Upgrade Tempo for Android

The files in `reference/` are from my PC app (C#). Read them, but don't edit or compile them. Change only the Android code.

- Visualizer and analysis: `SpectrumAnalysis.cs`, `CircleVisualizer.cs` (radial bars mode), `WaveformLoader.cs`
- Colours and background: `AuroraBackground.cs` (includes `CoverPalette`), `ShellThumbnail.cs`, `MainWindow.Ambience.cs`, `MainWindow.MusicView.cs`
- Lyrics and covers: `SongText.cs`, `DisplayNames.cs`, `SongResolver.cs`, `SongMatcher.cs`, `OnlineLyrics.cs`, `OnlineCovers.cs`, `YouTubeCovers.cs`, `*Tests.cs`

## Rules for every phase
- Show me a plan for all phases first and wait for approval.
- Do one phase at a time. Commit, report, and stop so I can test on my phone.
- Check that each problem still exists before fixing it. If it is already fixed, say so.
- Write tests for new logic. Tests must not call real online services.
- Don't claim anything works unless you ran it. List what you couldn't test.
- Don't delete my playlists, favourites, stats, lyrics or covers. Use migrations for data changes.

# Phase 0: Fix existing bugs
1. Opening a video clears the music queue. Save queue, current song, position, shuffle and repeat; restore them paused, with the mini player, when the video closes. A second video must not overwrite the saved state with nothing. Keep video out of the notification.
2. `SessionRoutingPlayer`: override `isCommandAvailable()` and report the same commands to listeners, so Next stays in the notification during crossfade mode.
3. `normalizeKey()`: keep `\p{M}` so that दिन and दान are not merged as duplicates.
4. DJ Flow reads titles such as "Am I Wrong" as the key of A minor. Accept a key only in an explicit form, such as in brackets or next to a BPM.
5. Saving an audio mod must ask before overwriting one with the same name.

# Phase 1: Analyse each song once
Build one background analysis that decodes a song a single time and produces everything below. The visualizer, loudness and crossfade all read from it; remove the separate short-window decoding.

## Cache
- Save results on disk, keyed by URI, file size and modified time, with an analysis version number. A song is only analysed again if the file or the version changes.
- Analyse the current song first, then the next one. Low priority, cancellable, and never stall or crackle playback. Don't analyse the whole library at startup.
- Write the file safely so a killed app can't leave a half-written result. Limit the cache size.

## Spectrum
- Mono, 2048-sample Hann FFT, 30 frames per second, 48 log-spaced bands from 40 to 14000 Hz, +3.5 dB per octave above 500 Hz.
- Scale per song: 8th percentile = 0, 98.5th = 1, at least 6 dB apart.

## Whole-song loudness
- Measure integrated loudness with EBU R128 / ITU-R BS.1770 (K-weighting and gating) over the whole song, using all channels, plus the sample peak.
- Target -16 LUFS. ReplayGain tags take priority; convert them from their -18 LUFS reference.
- Keep gain within -6 to +6 dB, and don't boost a peak above -1 dBFS.
- Don't change the volume abruptly if analysis finishes while the song is playing.

## Silence mapping
- Record where sound starts and ends, using 50 ms windows and a threshold near -50 dBFS (one tunable constant).
- Only trim silence at the start and end, never in the middle. Don't trim between tracks meant to play gaplessly, such as a continuous album.
- Base the crossfade on the real end of the sound and start the next song at its real start.
- Until a song is analysed, only let the live quiet detector trigger in the last 5 seconds. It currently fires on any quiet second in the last 20.

# Phase 2: Visualizer
Use the spectrum from Phase 1. While it isn't ready, or for undecodable files or songs over 25 minutes, fall back to the live FFT.

## Drawing
1. Pick the frame from the current playback position, blending between the two nearest frames. Advance the position smoothly every screen frame, allowing for playback speed.
2. Look 40 ms ahead, as the PC does. Keep this offset as one constant I can tune, and check it on a real phone.
3. Smooth by elapsed time: attack 0.04 s, release 0.22 s.
4. Draw 96 bars, mirrored left and right, bass at the bottom and treble at the top.
5. Smooth neighbouring bars with weights 0.25 / 0.5 / 0.25. Remove the "harmonic" blend and the extra power boost.
6. The lowest 5 bass positions drive the ring and cover pulse.
7. Keep the strength setting, performance mode and the fade on pause.

## Speed
The visualizer must feel quick and smooth on a phone.
- Redraw on every display frame using `withFrameNanos`, reading the values in the draw phase only. `NowPlayingOverlay` currently collects `visualizerBands` near the top of the screen, which likely recomposes far more than the canvas. Measure and fix this.
- Allocate paints, arrays and colours once, not per frame.
- Show frame timing (jank) before and after on a release build.

# Phase 3: Artwork colours
Replace the logic in `ui/theme/ArtworkColorExtractor.kt` with the PC method. Keep its caching and letterbox zoom.
1. Palette (`CoverPalette.From`): shrink the cover so its longest side is 40 px; group pixels into 512 RGB bins (8 steps per channel); weight each pixel 1 + 2 x saturation; take up to 4 bins by weight that differ by more than 60 in RGB distance; pad with slightly lighter or darker copies. Black stays black and grey stays grey. Never invent a hue.
2. Visualizer tint (`DominantColor`): 24 px copy, skip near-black and near-white, favour saturated pixels, lift dark results to a peak channel of 140. Bars drift from -18 to +18 degrees of hue, bass to treble, with a soft glow.
3. Accent and text (`UpdateAmbientColours`): seed from the first truly colourful palette entry, keep the accent light enough to read, and use soft white for grey covers.
4. Songs without a cover use `CoverPalette.Around(accent)`.
5. Test with black, white, grey, single-colour and very colourful covers.

# Phase 4: Liquid background
Replace the stationary blob (`AmbientMeshBackdrop` in `ui/components/TempoMotionComponents.kt` and its use in Now Playing) with a port of `AuroraBackground`.
1. Keep its 6 moving colour points, wave warping, weighting (1 / d2^2), speeds and phases exactly.
2. Render into a small reused bitmap (54 x 96 in portrait, 96 x 54 in landscape) at 30 fps and stretch it smoothly. Don't use a live blur effect. Use the real screen aspect ratio; the PC clamps it at 0.6, which is too wide for a phone.
3. Draw the fluid with the dark veil over it. In the PC code the fluid pixels are fully opaque, so the base colour and blurred cover beneath are hidden and don't need porting.
4. Fade colours over about 1 second when the song changes.
5. Stop rendering when the screen is off, the app is in the background or Now Playing is closed. Hold still in performance mode or when animations are disabled.
6. Keep text readable. Don't change the light theme without asking me.

# Phase 5: Lyrics and covers

## Shared identification
1. Build one Kotlin `SongResolver` used by both lyrics and covers. Port the name cleaning, the query variants (at most four), and Deezer plus iTunes in parallel.
2. Port the scoring exactly: every candidate title word must be in the file's text, word coverage of at least 0.7, a known artist must match, length affects the score, and karaoke, tribute, remix and similar versions are penalised unless the file is one.
3. Support every script. Keep letters, digits and combining marks (`\p{L}`, `\p{N}`, `\p{M}`); दिन and दान must not match. If there is nothing to compare, reject the candidate.

## Lyrics
1. Try lrclib's exact lookup, then the searches in the PC order.
2. Accept a result only if the title matches, a known artist matches, and the length is within 20 s (8 s for titles of 4 characters or fewer). With no known artist, require 5 s.
3. Reject timed lyrics whose last line is more than 10 s past the end of the song. Prefer the closest length, then timed over plain.
4. Flag approximate timing when lengths differ by more than 6 s.
5. Remove the current "first synced result" fallback and stop stripping "remix" from titles.
6. At most about one lrclib request a second, with backoff on 429.
7. Read `.lrc` / `.txt` files beside songs, including `content://` tracks where Android permissions allow. If they don't, tell me the limitation.

## Covers
1. Use the artwork embedded in the file first. Then the matched Deezer/iTunes cover, then the album cover, then MusicBrainz.
2. YouTube is an optional last fallback, described below.
3. Add "This cover is wrong" (never offer that image again for this song) and "Look again".
4. Remember "no cover found" for 2 days, only when a service actually answered. Being offline is never remembered.
5. Validate downloaded images and limit their size. Don't keep every cover's bytes in memory.

## YouTube fallback (port `YouTubeCovers.cs`)
The Android `CoverArtFetcher` already searches YouTube every time. Replace that code with this.
1. Add a Settings switch, "Use YouTube as a cover fallback", off by default and saved across restarts.
2. When it is off, make no request to youtube.com or ytimg.com at all, including lookups by a video ID in the file name or tags.
3. When it is on, use it only after embedded art, Deezer/iTunes, the album cover and MusicBrainz have all failed. The PC tries YouTube earlier for remixes; don't copy that part.
4. Find the video by its ID in the file name or tags, otherwise by searching. A search result must contain at least 80% of the song's words, be within 12 s of its length, and not be a karaoke, live or cover version unless the file is one.
5. Try `maxresdefault`, `hq720`, then `hqdefault`, skip the grey placeholder, and crop to a square the way the PC does, including removing black bars.
6. "This cover is wrong" must work for YouTube covers too.
7. "Look again" must ignore the remembered "no cover" result. Turning the switch on must also clear those results, so YouTube gets a chance.
8. If YouTube's page format changes or the request fails, fail quietly and don't remember it as "no cover".

## One-time notification
The first time the switch is turned on, show this message once, with an OK button:

> YouTube fallback is on. If no other source has a cover, Tempo will search YouTube when you ask it to look, sending the song's title and artist. Thumbnails can sometimes be wrong. You can turn this off in Settings.

Save that it has been shown. Don't show it again after restarts or after switching off and on.

## Manual searches only
Tempo goes online only when I tap a button such as "Find cover", "Look again" or "Find lyrics". Nothing is looked up on startup, on track change, during a library scan or in the background. The switch only adds a source; it doesn't start a search.


# Phase 6: Shuffle, radio and search

## Shuffle with memory
- Save when each song was last played; keep it after a restart.
- Every song plays once before any repeats. Songs not heard recently tend to come earlier.
- Keep artists spread out. "Unknown Artist" must not count as one artist.
- Shuffling a large library must not freeze the screen.
- Keep one queue order for playing, "Up next" and "Play next".

## Smart radio
- Pick randomly, weighted by score, among the best matches, so the same song gives varied queues.
- Keep artist spacing and keep pushing down songs I usually skip.
- Allow a fixed random seed in tests.

## Typo-tolerant search
- "juce wrld" must find "Juice WRLD".
- Allow no typos in words of 1-3 letters, one in 4-7, two in 8 or more. Swapped letters count as one.
- Exact and prefix matches rank first. Work with every script.
- Search off the main thread and stay quick with thousands of songs.

# Not now
Don't add audio fingerprinting. Don't add BPM detection or beat-matched crossfade.

# Final report
A table of every item: done, already fixed or not done, with evidence, plus the phone tests I still need to run.
