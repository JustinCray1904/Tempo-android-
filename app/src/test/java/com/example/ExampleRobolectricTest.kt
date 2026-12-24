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

  @Test
  fun `artwork color extractor keeps monochrome covers greyscale despite dark tint noise`() {
    val bmp = android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888)
    for (y in 0 until 48) {
      for (x in 0 until 48) {
        val color = when {
          y < 16 -> android.graphics.Color.rgb(8, 13, 8) // slight dark green compression noise
          y < 32 -> android.graphics.Color.rgb(228, 228, 228)
          else -> android.graphics.Color.rgb(12, 12, 14)
        }
        bmp.setPixel(x, y, color)
      }
    }
    val palette = com.example.ui.theme.ArtworkColorExtractor.computeFromBitmap(
      bmp,
      androidx.compose.ui.graphics.Color(0xFFF5A623),
      androidx.compose.ui.graphics.Color(0xFF2DD4BF)
    )
    bmp.recycle()
    assertTrue("Expected monochrome cover detection", palette.isMonochrome)
    assertTrue("Expected dark bottom backdrop", palette.backdropBottom.red < 0.1f && palette.backdropBottom.green < 0.1f)
  }

  @Test
  fun `artwork color extractor preserves black base and exact single accent without green or brown hue drift`() {
    val bmp = android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888)
    for (y in 0 until 48) {
      for (x in 0 until 48) {
        val color = if (x in 16..31 && y in 16..31) {
          android.graphics.Color.rgb(225, 32, 48) // crisp red center on black background
        } else {
          android.graphics.Color.rgb(8, 8, 10)
        }
        bmp.setPixel(x, y, color)
      }
    }
    val palette = com.example.ui.theme.ArtworkColorExtractor.computeFromBitmap(
      bmp,
      androidx.compose.ui.graphics.Color(0xFFF5A623),
      androidx.compose.ui.graphics.Color(0xFF2DD4BF)
    )
    bmp.recycle()
    assertTrue("Expected red primary dominance", palette.primary.red > palette.primary.green * 1.8f && palette.primary.red > palette.primary.blue * 1.5f)
    assertTrue("Expected companion hue to remain red-toned (no +42deg orange/green shift)", palette.secondary.red > palette.secondary.green * 1.4f)
    assertTrue("Expected black/charcoal base backdrop on dark cover", palette.backdropTop.red < 0.16f && palette.backdropBottom.red < 0.08f)
  }
}

