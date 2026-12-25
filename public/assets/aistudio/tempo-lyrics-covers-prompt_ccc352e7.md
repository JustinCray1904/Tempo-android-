# Task: Make Tempo's Android lyrics and cover matching work like the PC version

The files in `reference-matching/` are from my PC app (C#). Read them, but don't edit or compile them. Change only the Android code.

- `SongText.cs`, `DisplayNames.cs`: cleaning names, splitting artist and title, comparing text
- `SongResolver.cs`: identifying the song using Deezer and iTunes
- `SongMatcher.cs`: scoring and rejecting candidates
- `OnlineLyrics.cs`: choosing lyrics from lrclib.net
- `OnlineCovers.cs`: finding, caching and rejecting covers
- `YouTubeCovers.cs`: the YouTube thumbnail lookup, used here only as an optional fallback
- `*Tests.cs`: expected behaviour. Port these to Kotlin tests first.

Android code to change: `data/lyrics/LyricsRepository.kt`, `data/artwork/CoverArtFetcher.kt`, and their callers.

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

## Rules
- Don't delete lyrics or covers already saved. Don't cache a failed or rejected match.
- Show me a plan before coding.
- Tests must not call the real services; use saved sample responses.
- Don't claim anything works unless you ran it.

## Check on a phone
Switch off (confirm no YouTube requests), switch on (message appears once), restart, toggle again. Then check: Non-English titles, remixes, "Official Video" file names, a wrong uploader as artist, offline, and a song that has no match. Report each result.
