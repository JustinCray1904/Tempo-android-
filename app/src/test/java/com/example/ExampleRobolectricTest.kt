package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `intelligence store indexes tracks by uri and detects replaced file fingerprint`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = com.example.intelligence.TempoIntelligenceStore.getInstance(context)
    val tempFile = java.io.File.createTempFile("tempo_fp_test", ".mp3", context.cacheDir)
    try {
      tempFile.writeBytes(ByteArray(128) { 1 })
      val fileUri = android.net.Uri.fromFile(tempFile).toString()
      val track = com.example.data.model.Track(
        id = "fp1",
        uri = fileUri,
        title = "Fingerprint Song",
        artist = "Tempo",
        album = "Unit",
        durationMs = 120_000L
      )
      store.indexTracks(listOf(track))
      org.junit.Assert.assertEquals(track, store.trackByUri(fileUri))

      val fpBefore = com.example.intelligence.AudioContextIntelligence.readFileFingerprint(context, fileUri)
      org.junit.Assert.assertEquals(128L, fpBefore.sizeBytes)

      tempFile.writeBytes(ByteArray(256) { 2 })
      val fpAfter = com.example.intelligence.AudioContextIntelligence.readFileFingerprint(context, fileUri)
      org.junit.Assert.assertEquals(256L, fpAfter.sizeBytes)
      org.junit.Assert.assertTrue(fpBefore.sizeBytes != fpAfter.sizeBytes)
    } finally {
      tempFile.delete()
    }
  }

  @Test
  fun `lyrics repository extractLyricsFromJson rejects json null and literal null strings`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val cache = com.example.data.cache.TempoAssetCache(context)
    val repo = com.example.data.lyrics.LyricsRepository(context, cache)

    org.junit.Assert.assertNull(repo.extractLyricsFromJson("""{"syncedLyrics":null,"plainLyrics":null}"""))
    org.junit.Assert.assertNull(repo.extractLyricsFromJson("""{"syncedLyrics":"null","plainLyrics":"NULL"}"""))
    org.junit.Assert.assertNull(repo.extractLyricsFromJson("""{"syncedLyrics":"   ","plainLyrics":""}"""))
    org.junit.Assert.assertEquals(
      "Clean plain lyric",
      repo.extractLyricsFromJson("""{"syncedLyrics":null,"plainLyrics":"Clean plain lyric"}""")
    )
    org.junit.Assert.assertEquals(
      "[00:01.00] Synced line",
      repo.extractLyricsFromJson("""{"syncedLyrics":"[00:01.00] Synced line","plainLyrics":"Plain line"}""")
    )
  }
}
