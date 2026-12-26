# Task: Tempo redesign and fixes

`design-reference/` holds three design images and the waveform code from my PC app (C#). Use them as references only, and don't compile or ship anything from that folder. `icon/` holds my finished app icon: copy those files into the app as described in Phase 0. `icon/original/` is my source logo, for reference. `ui-icons/` holds the icons for the app interface.

## Rules
- Show me a plan and wait for approval. Then do one phase at a time, commit, list changed files and stop so I can test.
- Check each bug in the code before fixing it. Find the cause and show evidence; don't guess.
- Don't claim anything works unless you ran it. Keep my data and settings.
- Keep the current Now Playing layout and visualizer, and the current video screen, except where this file says otherwise.

# Phase 0: App icon
Follow `icon/ANTIGRAVITY-ICON.txt` exactly. Use the files as they are; don't redraw or resize them.

# Phase 1: Stability
1. **Notification and lock screen controls sometimes don't work or appear.** Test with crossfade on and off, after deck swaps, after a long pause, with the screen off, after closing a video and after swiping the app away. Fix the media session and foreground service handling.
2. **Audio stops mid-song and comes back.** Add temporary logging for audio focus, player state, underruns, errors, service lifecycle and the analysis job. Check whether background analysis competes with playback, and check Samsung battery restrictions. Tell me how to capture the log.
3. **Performance.** Measure CPU, memory, battery and dropped frames on a release build: playing with the screen on, screen off, and while analysing. Stop all visualizer and background drawing when not visible. Show before and after numbers.
4. **Cover finding is still inconsistent.** Log why each candidate is accepted or rejected, and fix what the log shows. A failed request (including YouTube HTTP errors or an unreadable page) must never be saved as "no cover".

# Phase 2: Light theme from the design
Add a new selectable theme. Keep the existing themes.
- Colours: `#171C26` text and dark surfaces, `#6C7689` secondary text, `#A4AAB7` decoration only (too faint for small text), `#FFFFFF` background. Font: Inter, bundled in the app with its licence.
- Flat and clean: no glass or blur in this theme, soft shadows, rounded corners.
- Icons: use the drawables in `ui-icons/res/drawable`, following `ui-icons/ICON-MAP.md`, across all themes. Copy them into `app/src/main/res/drawable` and credit "Solar Icon Set by 480 Design, CC BY 4.0" on an About or licences screen. Don't redraw them. If the app uses an icon that isn't listed, tell me.

# Phase 3: Library and playlist layout
The new layout applies to all themes; each theme keeps its own colours. In dark and glass themes, take accents from the current cover.

**Music page** (image 1 and the right screen of image 2)
- Title and song count; Audio Mod, search and refresh at the top right.
- Songs / Albums / Artists as text tabs with an underline that slides.
- Play (dark), Shuffle (light) and DJ buttons in one row; Sort and Filter below.
- Song rows without boxes: cover, title, artist and duration, menu. The playing row has a soft highlight and moving equalizer bars. Favourite stays available in the menu and mini player.
- Dark mini player with rounded top corners, joined to the bottom tab bar: cover, title, artist, active audio mod, favourite, play/pause. Swipe it sideways to skip.

**Playlist, album and artist pages** (right screen of image 2)
- Back and search at the top; square cover beside type, song count, name and artist; action icons; Play and Shuffle; numbered song list; the same mini player.
- Keep every current playlist action, such as reorder, remove, rename and cover change.

# Phase 4: Waveform seek bar
- Settings option "Seek bar style": Normal (default) or Waveform. Save the choice.
- Follow `WaveformBar.cs`, `WaveformCache.cs` and `WaveformLoader.cs`, and the look in image 2: thin rounded bars, played part solid, rest faded.
- Get the peaks from the existing single-pass song analysis, so songs aren't decoded twice. Cache them.
- Show the normal bar until the waveform is ready. Support tap and drag to seek, with a time preview and accessibility controls.
- Draw cheaply: compute bar shapes once per size, and only update the played part.

# Phase 5: Motion
Smooth but light. Use Compose's built-in animations; no new animation library.
- Tabs: the indicator and page move together and follow my finger, about 200 ms. The current tab animation is too slow.
- Mini player expands into Now Playing with the cover moving between them; dragging down reverses it.
- Gentle press feedback, list reordering and fades between covers and theme colours.
- Respect Android's "remove animations" setting and the app's performance mode. No added jank.

# Phase 6: Interface fixes
1. **Screen sizes.** Support small and large phones, tablets, split screen, landscape and large font sizes. Nothing clipped or stretched; use two panes or more columns on wide screens.
2. **Octagon shape** inside the play button and behind the default music note. Likely a shadow showing through a see-through surface; confirm, then fix. The default note cover should be glass in the glass theme, like the play button.
3. **All four Now Playing drawers** (Audio Mod, Equalizer, Sleep, Up Next) must take accent colours from the current cover, as Equalizer already does.
4. **Video:** the bottom control bar ends where its buttons end, not at the screen edge. On narrow screens it scrolls. Don't otherwise redesign it.
5. **Video play button in the glass theme:** give it a darker fill so it stays visible on a white frame. Same size and shape.

# Final report
A table: each item, done or not, evidence, and the phone test I should run.
