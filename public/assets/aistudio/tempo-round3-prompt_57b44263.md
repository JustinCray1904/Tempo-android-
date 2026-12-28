# Task: Tempo fixes, round 3

`screenshots/` is for reference only. Lock screen, notification, icons and landscape work well now: don't change them.

## Rules
- Show a short plan, then work one phase at a time: commit, list changed files, stop for testing.
- The causes below come from reading the code, not running it. Confirm each, and measure before and after on a release build.
- Current responsiveness is good. Keep it, and make every changed or new element follow the same screen-size rules (small phone, large phone, tablet, landscape, large fonts).

# Phase 1: Glass styling stuck on every theme
`NowPlayingOverlay.kt` hardcodes the glass play button and `showGlassThumb = true`, and styles the dock the same way in all themes. An earlier instruction of mine asked for "the glass play button" without limiting it to the glass theme.
- Use glass play button, seek thumb and dock only when `palette.isLiquidGlass`. Dark, Light and Clean Light each use their own solid styles.
- Check the mini player and other screens for the same mistake. Test switching themes without restarting.

# Phase 2: Lag, especially when switching songs
1. `LocalTempoPalette` is a `staticCompositionLocalOf` holding an animated palette, so each cover colour fade can recompose the whole app every frame. Animate only where colours are drawn, or change the palette once per song.
2. `MainActivity` reads `expandAnim.value` in composition, recomposing the main screen on every animation frame. Read it only in layout or draw lambdas.
3. `PlaybackQueueCoordinator.activeQueue` copies the whole list (about 900 songs) on each access, and every playback snapshot compares it. Keep an immutable list that changes only when the queue changes.
4. Cover colours are extracted twice per song (`MainActivity` and `NowPlayingOverlay`). Do it once and share it.
5. Move mood and audio-context work on song change off the main thread.
Target: tapping Next updates title and cover immediately; analysis, colours and lyrics follow without stutter.

# Phase 3: Waveform still slow
In `decodeWaveformPeaksOnly`, the sequential path sends one compressed frame per input buffer and waits on each call.
- Pack several frames into each input buffer where the format allows, fill all free inputs and drain all outputs, without idle 3 ms waits.
- Copy PCM in bulk instead of `get(k)` per sample.
- Log time to first bar and to full waveform for a 3-minute MP3 and M4A. Aim for under 0.3 s and 2 s; report the real numbers.

# Phase 4: Mini player
- Layout: cover, title and artist, previous, play/pause, next. Remove the heart.
- Smaller play/pause with no background, the same visual weight as previous and next, with 48dp touch targets.
- Apply to the video mini player where relevant. Long titles must not be squeezed out.

# Phase 5: Mini player open and close
Replace the current transition with a container expand, not a fade or a plain slide.
- The mini player card itself grows into Now Playing: its top edge rises to the top of the screen, and its sides and corners stretch to full screen.
- Mini player content fades out in the first 30%; Now Playing content fades in and rises slightly after that. The two never show together.
- Remove the flying cover copy and its handover.
- Follow the finger when dragging, finish with the fling, about 320 ms, no bounce. Closing reverses it exactly.
- Animate with clipping and transforms only, without re-measuring Now Playing every frame.
- Test tap, drag, reversing halfway, Back, landscape rail layout and reduced motion.

# Phase 6: Now Playing size and spacing
- Make the cover about 10% smaller, not tiny. Size cover and visualizer together so the longest bars never clip or crowd the header and title.
- Give the playback controls more room above and below, especially above the bottom dock.

# Phase 7: Contrast and highlighted song
- Highlighted row (`01`): a light accent tint (about 15%) with the normal primary text colour for the title, and the accent only for the equalizer bars or a thin edge marker.
- Check the contrast of secondary text, times, inactive icons and tab labels against the colour actually behind them, including blurred art.

# Phase 8: Theme switch transition
Remove the current one: the glowing ring drawn from the top right (`themeReveal` in `MainActivity.kt`) on top of every colour fading at once.
- Replace it with a true circular reveal: capture the current screen, apply the new theme instantly, then uncover it with a circle growing from the theme button I tapped, about 350 ms.
- No colour fading during a theme switch. Cover colour changes between songs can still fade, as described in Phase 2.
- In performance mode use a 150 ms crossfade; with animations disabled, switch instantly. Free the captured image afterwards.
- A system light/dark change switches without the reveal.

# Final report
Each item: done or not, evidence, and how I test it.
