package com.philippgitpush.kawa

import com.philippgitpush.kawa.data.preferredSubtitle
import com.philippgitpush.kawa.data.subtitleLanguageCode
import com.philippgitpush.kawa.data.subtitleMimeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitlePolicyTest {
    @Test
    fun explicitTagsTakePrecedenceOverLabels() {
        assertEquals("de", subtitleLanguageCode(" DEU-at ", "English"))
        assertEquals("en", subtitleLanguageCode("eng_US", null))
        assertEquals("no", subtitleLanguageCode("nb", null))
    }

    @Test
    fun missingTagsUseLabelsWithoutAssumingGerman() {
        assertEquals("en", subtitleLanguageCode(null, "Englisch (SDH)"))
        assertEquals("de", subtitleLanguageCode(" ", "German forced"))
        assertEquals("de", subtitleLanguageCode("und", "German"))
        assertNull(subtitleLanguageCode("und", "Track 1"))
        assertNull(subtitleLanguageCode(null, "Track 1"))
    }

    @Test
    fun formatIgnoresQueryAndFragment() {
        assertEquals("application/x-subrip", subtitleMimeType("/captions.SRT?file=.vtt"))
        assertEquals("text/x-ssa", subtitleMimeType("/captions.ass#x.srt"))
        assertEquals("application/ttml+xml", subtitleMimeType("/captions.dfxp"))
        assertEquals("text/vtt", subtitleMimeType("/stream?file=.ass"))
    }

    @Test
    fun preferenceIsStableWithinEachLanguage() {
        fun pick(vararg tracks: String) = tracks.toList().preferredSubtitle("de") { it.take(2) }
        assertEquals("de1", pick("fr", "en", "de1", "de2"))
        assertEquals("en", pick("fr", "en"))
        assertEquals("fr", pick("fr", "it"))
        assertNull(pick())
    }
}
