package com.philippgitpush.kawa

import com.philippgitpush.kawa.data.HlsProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsProbeTest {
    @Test
    fun sumsSegmentDurations() {
        val playlist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:12
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXTINF:11.600,
            ../x/seg-1-v1-a1.ts
            #EXTINF:9.960,
            ../x/seg-2-v1-a1.ts
            #EXTINF:7.920,
            ../x/seg-3-v1-a1.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        assertEquals(29L, HlsProbe.durationSeconds(playlist))
    }

    @Test
    fun masterPlaylistHasNoOwnDuration() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=637503,RESOLUTION=852x480
            ../n/index-v1-a1.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4083403,RESOLUTION=1920x1080
            ../x/index-v1-a1.m3u8
        """.trimIndent()
        assertNull(HlsProbe.durationSeconds(master))
    }

    @Test
    fun emptyPlaylistHasNoDuration() {
        assertNull(HlsProbe.durationSeconds("#EXTM3U"))
        assertNull(HlsProbe.durationSeconds(""))
    }
}
