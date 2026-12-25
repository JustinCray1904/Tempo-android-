package com.example

import com.example.data.model.AnimationIntensity
import com.example.data.model.AudioModParams
import com.example.data.model.BuiltInPresets
import com.example.data.model.formatDuration
import com.example.data.repository.TempModCodec
import com.example.data.repository.TempModParseResult
import com.example.playback.TempoDspMath
import com.example.ui.motion.resolveMotionConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TempoCoreUnitTest {

    @Test
    fun tapeModeLocksSpeedAndPitchForZeroStretchMud() {
        val daycore = AudioModParams().withTapeSpeed(84)
        assertTrue(daycore.tapeMode)
        assertEquals(0.84f, daycore.speedRatio, 0.001f)
        // Clean resampling invariant: pitchRatio == speedRatio in Tape mode
        assertEquals(daycore.speedRatio, daycore.effectivePitchRatio, 0.0001f)
        assertEquals(-3.0f, daycore.effectivePitchSemitones, 0.1f)
    }

    @Test
    fun independentModeDecouplesSpeedAndPitch() {
        val custom = AudioModParams(enabled = true, tapeMode = false, speedPercent = 100, pitchSemitones = -6f)
        assertEquals(1.0f, custom.speedRatio, 0.001f)
        assertTrue(custom.effectivePitchRatio < 0.72f && custom.effectivePitchRatio > 0.69f)
    }

    @Test
    fun perceptualReverbCurveMakesLowValuesAudible() {
        val wet24 = AudioModParams.perceptualReverbWet(24)
        val wet100 = AudioModParams.perceptualReverbWet(100)
        // Square-root curve keeps 24% clearly audible (~49% of max wet)
        assertTrue("Expected audible wet mix at 24%, got $wet24", wet24 > 0.25f)
        assertTrue(wet100 > wet24)
        assertEquals(0f, AudioModParams.perceptualReverbWet(0), 0.0001f)
    }

    @Test
    fun equalPowerCrossfadePreservesConstantEnergy() {
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { p ->
            val (outGain, inGain) = TempoDspMath.equalPowerGains(p)
            val energy = outGain * outGain + inGain * inGain
            assertEquals(1f, energy, 0.001f)
        }
    }

    @Test
    fun sleepFadeSmoothlyRampsDownOverFinalWindow() {
        assertEquals(1f, TempoDspMath.sleepFadeGain(10_000L), 0.001f)
        assertEquals(0.5f, TempoDspMath.sleepFadeGain(2_500L), 0.001f)
        assertEquals(0f, TempoDspMath.sleepFadeGain(0L), 0.001f)
    }

    @Test
    fun softLimiterPreventsClipping() {
        val huge = TempoDspMath.softLimit(2.5f)
        assertTrue("Limiter must keep output < 1.0, got $huge", huge < 1.0f && huge > 0.85f)
        assertEquals(0.4f, TempoDspMath.softLimit(0.4f), 0.0001f)
    }

    @Test
    fun tempModCodecRoundTripsAndValidatesConstraints() {
        val params = AudioModParams(
            enabled = true,
            tapeMode = false,
            speedPercent = 92,
            pitchSemitones = -2.5f,
            reverbAmount = 36,
            echoAmount = 18,
            bassBoostAmount = 44,
            lowPassHz = 4200,
            highPassHz = 80,
            saturationAmount = 15
        )
        val json = TempModCodec.encode("Midnight Velvet", params)
        val decoded = TempModCodec.decode(json)
        assertTrue(decoded is TempModParseResult.Success)
        val mod = (decoded as TempModParseResult.Success).mod
        assertEquals("Midnight Velvet", mod.name)
        assertEquals(92, mod.speedPercent)
        assertEquals(36, mod.reverbAmount)
        assertTrue(abs(mod.pitchSemitones - (-2.5f)) < 0.01f)

        // Built-in name collision rejected
        val collisionJson = TempModCodec.encode("Daycore", params)
        assertTrue(TempModCodec.decode(collisionJson) is TempModParseResult.Error)

        // Oversized (>64 KB) rejected
        val hugeJson = "a".repeat(TempModCodec.MAX_FILE_BYTES + 10)
        assertTrue(TempModCodec.decode(hugeJson) is TempModParseResult.Error)
    }

    @Test
    fun performanceModeImmediatelyDisablesHeavyMotion() {
        val perf = resolveMotionConfig(
            performanceModeEnabled = true,
            requestedIntensity = AnimationIntensity.FLUID,
            ambientGlowEnabled = true,
            liveVisualizerEnabled = true,
            hapticsEnabled = true
        )
        assertTrue(perf.performanceModeEnabled)
        assertEquals(AnimationIntensity.REDUCED, perf.effectiveIntensity)
        assertFalse(perf.enableAmbientMesh)
        assertFalse(perf.enableVisualizer)
        assertFalse(perf.enableSpringPhysics)

        val fluid = resolveMotionConfig(
            performanceModeEnabled = false,
            requestedIntensity = AnimationIntensity.FLUID,
            ambientGlowEnabled = true,
            liveVisualizerEnabled = true,
            hapticsEnabled = true
        )
        assertTrue(fluid.enableAmbientMesh)
        assertTrue(fluid.enableVisualizer)
        assertTrue(fluid.enableSpringPhysics)
    }

    @Test
    fun builtInPresetsIncludeFullTempoAndAudiomackSuite() {
        val names = BuiltInPresets.all.map { it.name }
        assertTrue(names.contains("Slowed + Reverb"))
        assertTrue(names.contains("Daycore"))
        assertTrue(names.contains("Sped Up"))
        assertTrue(names.contains("Nightcore"))
        assertTrue(names.contains("Vaporwave"))
        assertTrue(names.contains("Lo-fi"))
        assertTrue(names.contains("Muffled"))
        assertTrue(names.contains("Echo"))
        assertTrue(names.contains("Telephone"))
        assertTrue(names.contains("Bass Boost"))
        assertEquals("3:05", formatDuration(185_000L))
    }

    @Test
    fun themePalettesSupportDarkLightAndLiquidGlass() {
        val dark = com.example.ui.theme.paletteFor(com.example.data.model.TempoThemeMode.DARK)
        val light = com.example.ui.theme.paletteFor(com.example.data.model.TempoThemeMode.LIGHT)
        val glass = com.example.ui.theme.paletteFor(com.example.data.model.TempoThemeMode.LIQUID_GLASS)

        assertFalse(dark.isLight)
        assertFalse(dark.isLiquidGlass)
        assertTrue(light.isLight)
        assertFalse(light.isLiquidGlass)
        assertFalse(glass.isLight)
        assertTrue(glass.isLiquidGlass)

        // Ensure Liquid Glass sheets & floating nav bar stay heavily frosted so background text never bleeds through
        assertTrue("Expected opaque glass sheet surface, got alpha=${glass.sheetSurface.alpha}", glass.sheetSurface.alpha >= 0.94f)
        assertTrue("Expected high-opacity glass bar, got alpha=${glass.glassBar.alpha}", glass.glassBar.alpha >= 0.90f)
    }

    @Test
    fun accentColorsDynamicallyUpdateAllThreeThemes() {
        val accents = com.example.data.model.TempoAccentColor.entries
        assertTrue(accents.size >= 6)
        val oceanDark = com.example.ui.theme.paletteFor(
            com.example.data.model.TempoThemeMode.DARK,
            com.example.data.model.TempoAccentColor.OCEAN
        )
        val amberDark = com.example.ui.theme.paletteFor(
            com.example.data.model.TempoThemeMode.DARK,
            com.example.data.model.TempoAccentColor.AMBER
        )
        val coralGlass = com.example.ui.theme.paletteFor(
            com.example.data.model.TempoThemeMode.LIQUID_GLASS,
            com.example.data.model.TempoAccentColor.CORAL
        )
        assertTrue(oceanDark.primary != amberDark.primary)
        assertEquals(com.example.data.model.TempoAccentColor.OCEAN, oceanDark.accent)
        assertEquals(com.example.data.model.TempoAccentColor.CORAL, coralGlass.accent)
    }

    @Test
    fun systemThemeFollowsDeviceDarkOrLight() {
        val sysDark = com.example.ui.theme.paletteFor(
            mode = com.example.data.model.TempoThemeMode.SYSTEM,
            systemIsDark = true
        )
        val sysLight = com.example.ui.theme.paletteFor(
            mode = com.example.data.model.TempoThemeMode.SYSTEM,
            systemIsDark = false
        )
        assertFalse(sysDark.isLight)
        assertTrue(sysLight.isLight)
    }

    @Test
    fun fuzzyFilenameResolverCleansTagsAndStacksHighestQuality() {
        val rawTitle = "Juice WRLD - Lucid Dreams (Prod. Deefxult) [320kbps].mp3"
        val (artist, title) = com.example.intelligence.TrackMetadataIntelligence.inferArtistAndTitle(
            rawTitle = rawTitle,
            rawArtist = "<unknown>"
        )
        assertEquals("Juice WRLD", artist)
        assertEquals("Lucid Dreams", title)

        val mp3Track = com.example.data.model.Track(
            id = "1",
            uri = "content://media/1.mp3",
            title = rawTitle,
            artist = "<unknown>",
            album = "Downloads",
            durationMs = 240_000L,
            mimeType = "audio/mpeg"
        )
        val flacTrack = com.example.data.model.Track(
            id = "2",
            uri = "content://media/2.flac",
            title = "Juice WRLD - Lucid Dreams",
            artist = "Juice WRLD",
            album = "GBGR",
            durationMs = 241_000L,
            mimeType = "audio/flac"
        )
        val stacked = com.example.intelligence.TrackMetadataIntelligence.organizeLibrary(listOf(mp3Track, flacTrack))
        assertEquals(1, stacked.size)
        assertEquals("2", stacked.first().primary.id)
        assertEquals("FLAC", stacked.first().qualityLabel)
        assertEquals(1, stacked.first().duplicateVersions.size)
    }

    @Test
    fun remixGroupingAndFolderMoodClassifierWorkAutomatically() {
        val original = com.example.data.model.Track(
            id = "orig",
            uri = "content://music/midnight.flac",
            title = "Midnight Drive",
            artist = "Nova",
            album = "Album",
            durationMs = 190_000L,
            mimeType = "audio/flac"
        )
        val instrumental = original.copy(
            id = "inst",
            uri = "content://beats/midnight_inst.mp3",
            title = "Midnight Drive (Instrumental)",
            durationMs = 188_000L,
            mimeType = "audio/mpeg"
        )
        val slowed = original.copy(
            id = "slow",
            uri = "content://night/midnight_slowed.mp3",
            title = "Midnight Drive (Slowed + Reverb)",
            durationMs = 225_000L,
            mimeType = "audio/mpeg"
        )
        val stacked = com.example.intelligence.TrackMetadataIntelligence.organizeLibrary(listOf(instrumental, slowed, original))
        assertEquals(1, stacked.size)
        assertEquals("orig", stacked.first().primary.id)
        assertEquals(2, stacked.first().relatedRemixes.size)

        val loop = original.copy(id = "loop", durationMs = 30_000L)
        val acapella = original.copy(id = "acap", title = "Vocal Hook (Acapella)")
        val chill = original.copy(id = "chill", uri = "content://lofi/rain.mp3")
        val energy = original.copy(id = "gym", uri = "content://gym/sprint.mp3")
        val lateNight = original.copy(id = "night", title = "Midnight Highway")

        val ti = com.example.intelligence.TrackMetadataIntelligence
        assertEquals(com.example.intelligence.SmartMoodCategory.LOOPS_DEMOS, ti.classifyMood(loop))
        assertEquals(com.example.intelligence.SmartMoodCategory.ACAPELLA, ti.classifyMood(acapella))
        assertEquals(com.example.intelligence.SmartMoodCategory.CHILL, ti.classifyMood(chill))
        assertEquals(com.example.intelligence.SmartMoodCategory.ENERGY, ti.classifyMood(energy))
        assertEquals(com.example.intelligence.SmartMoodCategory.LATE_NIGHT, ti.classifyMood(lateNight))
    }

    @Test
    fun trueShuffleAvoidsBackToBackSameArtistWhenAlternativesExist() {
        val tracks = listOf(
            com.example.data.model.Track(id = "a1", uri = "u://a1", title = "A1", artist = "Artist A", album = "Al", durationMs = 180_000L),
            com.example.data.model.Track(id = "a2", uri = "u://a2", title = "A2", artist = "Artist A", album = "Al", durationMs = 180_000L),
            com.example.data.model.Track(id = "b1", uri = "u://b1", title = "B1", artist = "Artist B", album = "Al", durationMs = 180_000L),
            com.example.data.model.Track(id = "c1", uri = "u://c1", title = "C1", artist = "Artist C", album = "Al", durationMs = 180_000L),
            com.example.data.model.Track(id = "d1", uri = "u://d1", title = "D1", artist = "Artist D", album = "Al", durationMs = 180_000L)
        )
        val shuffled = com.example.intelligence.SmartQueueEngine.trueShuffle(
            tracks = tracks,
            startWith = tracks.first(),
            artistCooldown = 2,
            random = kotlin.random.Random(42)
        )
        assertEquals(tracks.size, shuffled.size)
        for (i in 1 until shuffled.size) {
            assertTrue(
                "Expected no back-to-back repeat for ${shuffled[i].artist}",
                shuffled[i].artist != shuffled[i - 1].artist
            )
        }
    }

    @Test
    fun djFlowAndVibeRadioRespectHarmonicCompatibility() {
        val qe = com.example.intelligence.SmartQueueEngine
        assertEquals(0, qe.camelotDistance("8A", "8A"))
        assertEquals(1, qe.camelotDistance("12A", "1A"))
        assertEquals(1, qe.camelotDistance("8A", "8B"))

        val highMatch = qe.djCompatibilityScore(
            com.example.intelligence.HarmonicProfile(120, "8A"),
            com.example.intelligence.HarmonicProfile(124, "9A")
        )
        val clash = qe.djCompatibilityScore(
            com.example.intelligence.HarmonicProfile(80, "1A"),
            com.example.intelligence.HarmonicProfile(150, "6B")
        )
        assertTrue("Expected compatible DJ score > clash score ($highMatch vs $clash)", highMatch > clash + 0.4f)

        val seed = com.example.data.model.Track(id = "s", uri = "u://s", title = "Seed", artist = "A", album = "X", durationMs = 180_000L)
        val edgeMatch = com.example.data.model.Track(id = "e", uri = "u://e", title = "Edge", artist = "B", album = "Y", durationMs = 180_000L)
        val other = com.example.data.model.Track(id = "o", uri = "u://o", title = "Other", artist = "D", album = "W", durationMs = 180_000L)

        val profiles = mapOf(
            "s" to com.example.intelligence.HarmonicProfile(120, "8A"),
            "e" to com.example.intelligence.HarmonicProfile(122, "8A"),
            "o" to com.example.intelligence.HarmonicProfile(160, "3B")
        )
        val djOrder = qe.buildDjFlowQueue(seed, listOf(seed, other, edgeMatch), profiles) { it.id }
        assertEquals("e", djOrder[1].id)

        val radio = qe.buildVibeRadioQueue(
            seed = seed,
            pool = listOf(seed, other, edgeMatch),
            vibeEdges = mapOf("s" to mapOf("e" to 5)),
            moodByHash = emptyMap(),
            profiles = profiles,
            hashFor = { it.id }
        )
        assertEquals("s", radio.first().id)
        assertEquals("e", radio[1].id)
    }

    @Test
    fun listenScoringAndForgottenGemsDecayWork() {
        val se = com.example.intelligence.SmartStatsEngine
        val now = 1_700_000_000_000L
        val tenDaysAgo = now - 10L * 24L * 60L * 60L * 1000L

        val topTrack = com.example.data.model.Track(id = "h1", uri = "u://1", title = "Top Track", artist = "A", album = "X", durationMs = 200_000L)
        val secondTrack = com.example.data.model.Track(id = "h2", uri = "u://2", title = "Second", artist = "B", album = "Y", durationMs = 200_000L)
        val skippedTrack = com.example.data.model.Track(id = "h3", uri = "u://3", title = "Skipped", artist = "C", album = "Z", durationMs = 200_000L)

        var snap = com.example.intelligence.SmartStatsSnapshot()
        // Early skip penalizes score
        snap = se.recordListenOutcome(snap, "h3", listenRatio = 0.08f, nowMs = tenDaysAgo)
        assertTrue(snap.statsByHash["h3"]!!.totalScore < 0f)
        assertEquals(1, snap.statsByHash["h3"]!!.earlySkips)

        // Completion boosts score & play count
        snap = se.recordListenOutcome(snap, "h1", listenRatio = 0.90f, nowMs = tenDaysAgo)
        assertEquals(1, snap.statsByHash["h1"]!!.completions)
        assertTrue(snap.statsByHash["h1"]!!.totalScore > 1.5f)

        // Outro skip (85-96%) is neutral/mild positive, NOT punished as early skip
        snap = se.recordListenOutcome(snap, "h1", listenRatio = 0.92f, nowMs = tenDaysAgo, manualOutroSkip = true)
        assertEquals(1, snap.statsByHash["h1"]!!.outroSkips)
        assertEquals(0, snap.statsByHash["h1"]!!.earlySkips)

        // Below threshold (<= 15 plays), mostPlayedTrack stays hidden (returns null)
        repeat(5) {
            snap = se.recordListenOutcome(snap, "h2", listenRatio = 0.98f, nowMs = tenDaysAgo)
        }
        val tracks = listOf(topTrack, secondTrack, skippedTrack)
        assertEquals(null, se.mostPlayedTrack(tracks, snap, hashFor = { it.id }))

        // Once a track strictly exceeds 15 plays (> 15), it becomes #1 Most Played
        repeat(11) {
            snap = se.recordListenOutcome(snap, "h2", listenRatio = 0.98f, nowMs = tenDaysAgo)
        }
        assertEquals("h2", se.mostPlayedTrack(tracks, snap, hashFor = { it.id })?.first?.id)

        // When another track surpasses h2's play count, it dynamically takes over #1 Most Played
        repeat(17) {
            snap = se.recordListenOutcome(snap, "h1", listenRatio = 0.98f, nowMs = tenDaysAgo)
        }
        assertEquals("h1", se.mostPlayedTrack(tracks, snap, hashFor = { it.id })?.first?.id)

        val gems = se.forgottenGems(tracks, snap, hashFor = { it.id }, nowMs = now, minDaysUnplayed = 7L)
        assertTrue(gems.containsAll(listOf(topTrack, secondTrack)))
    }

    @Test
    fun loudnessNormalizationAndSmartCrossfadeClampSafely() {
        val ai = com.example.intelligence.AudioContextIntelligence
        assertEquals(6f, ai.computeNormalizationGainDb(0.02f), 0.001f)
        assertEquals(-6f, ai.computeNormalizationGainDb(0.90f), 0.001f)
        val linear = ai.dbToLinearGain(6f)
        assertTrue("Expected -6..+6 dB pre-limiter linear gain, got $linear", linear in 0.5f..2.0f)
        val limited = com.example.playback.TempoDspMath.softLimit(0.8f * linear)
        assertTrue("Limiter must keep boosted peak < 1.0, got $limited", limited < 1.0f)

        assertEquals(0L, ai.smartCrossfadeMs(configuredSeconds = 0, outgoingTailIsQuiet = false))
        assertEquals(0L, ai.smartCrossfadeMs(configuredSeconds = 6, outgoingTailIsQuiet = true))
        assertEquals(6_000L, ai.smartCrossfadeMs(configuredSeconds = 6, outgoingTailIsQuiet = false))
    }

    @Test
    fun calibratedFilenameCleanerHandlesProducerAndLeakPatterns() {
        val ti = com.example.intelligence.TrackMetadataIntelligence

        val (a1, t1) = ti.inferArtistAndTitle("(guitar,gunna) Calendar @prodbypesto 18...", "Local File")
        assertEquals("Calendar", t1)
        assertEquals("prodbypesto", a1)

        val (a2, t2) = ti.inferArtistAndTitle("(loop) green bean 136 bmin @prod.r...", "Local File")
        assertEquals("green bean", t2)
        assertTrue("Expected non-generic artist for loop, got '$a2'", a2 != "Local File")

        val (a3, t3) = ti.inferArtistAndTitle("(s) @blaxtone - 'Never Give You Up' [", "Local File")
        assertEquals("Never Give You Up", t3)
        assertEquals("blaxtone", a3)

        val (a4, t4) = ti.inferArtistAndTitle("(Tjay, Chris Brown) Bino - For My Bro", "Local File")
        assertEquals("Bino", a4)
        assertEquals("For My Bro", t4)

        val (a5, t5) = ti.inferArtistAndTitle("21 Savage feat Metro Boomin Glock", "Local File")
        assertTrue("Expected artist to include 21 Savage, got '$a5'", a5.contains("21 Savage"))
        assertTrue("Expected cleaned title, got '$t5'", t5.isNotBlank())

        // Mood classification for producer beats & loops
        val loopTrack = com.example.data.model.Track(
            id = "l1",
            uri = "content://downloads/green_bean.mp3",
            title = "(loop) green bean 136 bmin @prod.r",
            artist = "Local File",
            album = "Imported",
            durationMs = 208_000L
        )
        assertEquals(com.example.intelligence.SmartMoodCategory.LOOPS_DEMOS, ti.classifyMood(loopTrack))

        val beatTrack = com.example.data.model.Track(
            id = "b1",
            uri = "content://downloads/calendar.mp3",
            title = "(guitar,gunna) Calendar @prodbypesto 18...",
            artist = "Local File",
            album = "Imported",
            durationMs = 109_000L
        )
        assertEquals(com.example.intelligence.SmartMoodCategory.BEATS, ti.classifyMood(beatTrack))
    }

    @Test
    fun harmonicParserExtractsInlineBpmAndKey() {
        val profile = com.example.intelligence.SmartQueueEngine.estimateHarmonicProfile(
            contentHash = "hk1",
            title = "(loop) green bean 136 bmin @prod.r",
            durationMs = 208_000L,
            mood = com.example.intelligence.SmartMoodCategory.LOOPS_DEMOS
        )
        assertEquals(136, profile.bpm)
        assertEquals("10A", profile.camelotKey)
    }

    @Test
    fun customBackgroundAllowsZeroMinimumBlur() {
        assertEquals(0f, com.example.data.local.AppPreferences.MIN_CUSTOM_BG_BLUR, 0.001f)
        assertTrue(
            com.example.data.local.AppPreferences.MAX_CUSTOM_BG_BLUR >
                com.example.data.local.AppPreferences.MIN_CUSTOM_BG_BLUR
        )
    }

    @Test
    fun unicodeTitlesNormalizeAndPunctuationOnlyTitlesNeverCollapse() {
        val ti = com.example.intelligence.TrackMetadataIntelligence
        val jp = com.example.data.model.Track(id = "jp", uri = "u://jp", title = "東京の夜", artist = "A", album = "X", durationMs = 180_000L)
        val ar = com.example.data.model.Track(id = "ar", uri = "u://ar", title = "أغنية الليل", artist = "B", album = "X", durationMs = 180_000L)
        val ru = com.example.data.model.Track(id = "ru", uri = "u://ru", title = "Ночь в городе", artist = "C", album = "X", durationMs = 180_000L)
        val ko = com.example.data.model.Track(id = "ko", uri = "u://ko", title = "서울의 밤", artist = "D", album = "X", durationMs = 180_000L)
        val punct1 = com.example.data.model.Track(id = "p1", uri = "u://p1", title = "...", artist = "E", album = "X", durationMs = 180_000L)
        val punct2 = com.example.data.model.Track(id = "p2", uri = "u://p2", title = "!!!", artist = "E", album = "X", durationMs = 180_000L)

        val stacked = ti.organizeLibrary(listOf(jp, ar, ru, ko, punct1, punct2))
        assertEquals("All distinct Unicode and punctuation-only tracks must stay separate", 6, stacked.size)
    }

    @Test
    fun pcmRmsTailSilenceAndReplayGainHeaderParsingWork() {
        val ai = com.example.intelligence.AudioContextIntelligence
        val quiet = ShortArray(2048) { 10 }
        val loud = ShortArray(2048) { 18_000 }
        val quietRms = ai.computePcm16Rms(quiet)
        val loudRms = ai.computePcm16Rms(loud)
        assertTrue("Loud RMS ($loudRms) must exceed quiet RMS ($quietRms)", loudRms > quietRms * 100f)
        assertTrue(ai.detectTailSilencePcm16(quiet))
        assertFalse(ai.detectTailSilencePcm16(loud))

        val header = "ID3\u0003TXXX\u0000REPLAYGAIN_TRACK_GAIN\u0000-4.25 dB\u0000".toByteArray(Charsets.ISO_8859_1)
        assertEquals(-4.25f, ai.parseReplayGainDbFromHeader(header) ?: 0f, 0.01f)
    }

    @Test
    fun staleVersionOneAnalysisEntriesAreDiscardedByCodec() {
        val codec = com.example.intelligence.SmartStatsCodec
        val snap = com.example.intelligence.SmartStatsSnapshot(
            analysisByHash = mapOf(
                "old" to com.example.intelligence.AudioAnalysisEntry(contentHash = "old", analysisVersion = 2),
                "new" to com.example.intelligence.AudioAnalysisEntry(contentHash = "new", analysisVersion = 3, bpm = 128, camelotKey = "8A")
            )
        )
        val decoded = codec.decode(codec.encode(snap))
        assertFalse("Stale v2 entry must be discarded", decoded.analysisByHash.containsKey("old"))
        assertTrue("Current v3 entry must be kept", decoded.analysisByHash.containsKey("new"))
    }

    @Test
    fun unknownTracksDoNotInventFakeBpmOrKeyAndDjFlowReportsInsufficientData() {
        val qe = com.example.intelligence.SmartQueueEngine
        val unknownProfile = qe.estimateHarmonicProfile(
            contentHash = "abc123",
            title = "Untitled Song",
            durationMs = 200_000L,
            mood = com.example.intelligence.SmartMoodCategory.ALL
        )
        assertEquals(null, unknownProfile.bpm)
        assertEquals(null, unknownProfile.camelotKey)

        val tracks = (1..3).map {
            com.example.data.model.Track(id = "u$it", uri = "u://$it", title = "Song $it", artist = "A", album = "X", durationMs = 180_000L)
        }
        val res = qe.buildDjFlowResult(tracks.first(), tracks, emptyMap()) { it.id }
        assertFalse("DJ Flow must report insufficient data when BPM/key tags are absent", res.hasEnoughData)
        assertEquals(0, res.tracksWithHarmonicData)
        assertEquals(3, res.queue.size)
    }

    @Test
    fun uriMappingsPersistAcrossCodecAndDetectReplacedFiles() {
        val codec = com.example.intelligence.SmartStatsCodec
        val mapping = com.example.intelligence.UriHashMapping(
            uri = "content://media/audio/42",
            contentHash = "realhash_42",
            sizeBytes = 4_200_000L,
            lastModifiedMs = 1_700_000_000_000L
        )
        val analysis = com.example.intelligence.AudioAnalysisEntry(
            contentHash = "realhash_42",
            analysisVersion = com.example.intelligence.AudioAnalysisEntry.ANALYSIS_VERSION,
            gainDbOffset = -1.5f,
            tailIsQuiet = true
        )
        val snap = com.example.intelligence.SmartStatsSnapshot(
            analysisByHash = mapOf("realhash_42" to analysis),
            uriMappings = mapOf(mapping.uri to mapping)
        )

        val decoded = codec.decode(codec.encode(snap))
        assertEquals(mapping, decoded.uriMappings[mapping.uri])

        // Legacy JSON without uriMappings field still decodes cleanly
        val legacyJson = """{"statsByHash":{},"vibeEdges":{},"analysisByHash":{}}"""
        assertTrue(codec.decode(legacyJson).uriMappings.isEmpty())

        val se = com.example.intelligence.SmartStatsEngine
        // Unchanged file skips re-analysis
        assertTrue(
            se.isCachedMappingValid(
                mapping = decoded.uriMappings[mapping.uri],
                analysis = decoded.analysisByHash[mapping.contentHash],
                currentSizeBytes = 4_200_000L,
                currentLastModifiedMs = 1_700_000_000_000L
            )
        )
        // Changed size triggers re-analysis
        assertFalse(
            se.isCachedMappingValid(
                mapping = decoded.uriMappings[mapping.uri],
                analysis = decoded.analysisByHash[mapping.contentHash],
                currentSizeBytes = 4_200_123L,
                currentLastModifiedMs = 1_700_000_000_000L
            )
        )
        // Changed lastModified triggers re-analysis
        assertFalse(
            se.isCachedMappingValid(
                mapping = decoded.uriMappings[mapping.uri],
                analysis = decoded.analysisByHash[mapping.contentHash],
                currentSizeBytes = 4_200_000L,
                currentLastModifiedMs = 1_700_000_005_000L
            )
        )
        // Stale v1 analysis or completely unavailable metadata forces re-check
        assertFalse(
            se.isCachedMappingValid(
                mapping = mapping,
                analysis = analysis.copy(analysisVersion = 1),
                currentSizeBytes = 4_200_000L,
                currentLastModifiedMs = 1_700_000_000_000L
            )
        )
        assertFalse(
            se.isCachedMappingValid(
                mapping = mapping.copy(sizeBytes = -1L, lastModifiedMs = -1L),
                analysis = analysis,
                currentSizeBytes = -1L,
                currentLastModifiedMs = -1L
            )
        )
    }

    @Test
    fun migrateFallbackHashMergesStatsAndVibeEdgesCleanly() {
        val se = com.example.intelligence.SmartStatsEngine
        val snap = com.example.intelligence.SmartStatsSnapshot(
            statsByHash = mapOf(
                "fb_a" to com.example.intelligence.TrackListenStats(
                    contentHash = "fb_a",
                    playCount = 2,
                    completions = 2,
                    totalScore = 4.0f,
                    lastPlayedMs = 2_000L,
                    firstSeenMs = 500L
                ),
                "real_a" to com.example.intelligence.TrackListenStats(
                    contentHash = "real_a",
                    playCount = 3,
                    earlySkips = 1,
                    completions = 2,
                    totalScore = 2.5f,
                    lastPlayedMs = 1_500L,
                    firstSeenMs = 1_000L
                )
            ),
            vibeEdges = mapOf(
                "fb_a" to mapOf("other_b" to 2, "real_a" to 1),
                "other_c" to mapOf("fb_a" to 4, "real_a" to 1)
            )
        )

        val migrated = se.migrateFallbackHash(snap, fallbackHash = "fb_a", realHash = "real_a")
        assertFalse(migrated.statsByHash.containsKey("fb_a"))
        val mergedStats = migrated.statsByHash["real_a"]!!
        assertEquals(5, mergedStats.playCount)
        assertEquals(4, mergedStats.completions)
        assertEquals(1, mergedStats.earlySkips)
        assertEquals(6.5f, mergedStats.totalScore, 0.001f)
        assertEquals(2_000L, mergedStats.lastPlayedMs)
        assertEquals(500L, mergedStats.firstSeenMs)

        assertFalse(migrated.vibeEdges.containsKey("fb_a"))
        assertEquals(2, migrated.vibeEdges["real_a"]?.get("other_b"))
        assertEquals(null, migrated.vibeEdges["real_a"]?.get("real_a"))
        assertEquals(5, migrated.vibeEdges["other_c"]?.get("real_a"))
        assertEquals(null, migrated.vibeEdges["other_c"]?.get("fb_a"))
    }

    @Test
    fun videoItemClassifiesShortsUnderFiveMinutesAndQualityBadges() {
        val shortVid = com.example.data.model.VideoItem(
            id = "v1",
            uri = "u://v1",
            title = "Short Clip",
            durationMs = 300_000L, // exactly 5m -> Short
            width = 1280,
            height = 720
        )
        val regularVid = com.example.data.model.VideoItem(
            id = "v2",
            uri = "u://v2",
            title = "Movie",
            durationMs = 300_001L, // > 5m -> Regular Video
            width = 1920,
            height = 1080
        )
        val uhdVid = regularVid.copy(id = "v3", width = 3840, height = 2160)
        val sdVid = shortVid.copy(id = "v4", durationMs = 0L, width = 640, height = 480)

        assertTrue(shortVid.isShort)
        assertFalse(regularVid.isShort)
        assertFalse(sdVid.isShort)
        assertEquals("720p", shortVid.qualityBadge)
        assertEquals("1080p", regularVid.qualityBadge)
        assertEquals("4K", uhdVid.qualityBadge)
        assertEquals("SD", sdVid.qualityBadge)
    }

    @Test
    fun peakingEqAndBeatTrackerRespondToSignal() {
        val biquad = TempoDspMath.Biquad()
        biquad.setPeakingEq(sampleRate = 44100f, centerHz = 910f, gainDb = 6f)
        var peakOut = 0f
        for (n in 0 until 512) {
            val x = kotlin.math.sin(2.0 * kotlin.math.PI * 910.0 * n / 44100.0).toFloat() * 0.4f
            val y = abs(biquad.process(x))
            if (y > peakOut) peakOut = y
        }
        assertTrue("Expected boosted 910Hz output > 0.55, got $peakOut", peakOut > 0.55f)

        val tracker = TempoDspMath.BeatTracker(44100)
        val quietEnergy = tracker.processFrame(peakOverall = 0.05f, bassEnergySum = 1f, sampleCount = 512)
        val beatEnergy = tracker.processFrame(peakOverall = 0.85f, bassEnergySum = 220f, sampleCount = 512)
        assertTrue("Expected beat energy ($beatEnergy) to spike above quiet ($quietEnergy)", beatEnergy > quietEnergy + 0.3f)
    }

    @Test
    fun artworkLiquidGlassDropsHardcodedLavenderStops() {
        val greenArt = com.example.ui.theme.ArtworkColorExtractor.fallback(
            accent = androidx.compose.ui.graphics.Color(0xFF22C994L),
            secondary = androidx.compose.ui.graphics.Color(0xFF059669L)
        )
        val palette = com.example.ui.theme.paletteFor(
            mode = com.example.data.model.TempoThemeMode.LIQUID_GLASS,
            accent = com.example.data.model.TempoAccentColor.EMERALD,
            artworkPalette = greenArt,
            hasCustomBackground = false
        )
        assertTrue(palette.isLiquidGlass)
        assertTrue(palette.usePureNeutralGlass)
        assertEquals(greenArt.primary, palette.primary)
        assertEquals(greenArt.backdropTop, palette.background)
        // Must not fall back to the default purple Liquid Glass background/bar
        assertTrue(palette.background != com.example.ui.theme.LiquidGlassTempoPalette.background)
        assertTrue(palette.glassBar != com.example.ui.theme.LiquidGlassTempoPalette.glassBar)
    }
}
