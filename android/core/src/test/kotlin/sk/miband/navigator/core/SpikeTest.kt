package sk.miband.navigator.core

import sk.miband.navigator.core.spike.LatencyStats
import sk.miband.navigator.core.spike.SizeProbe
import sk.miband.navigator.core.spike.SpikeMsg
import sk.miband.navigator.core.spike.SpikeVerdict
import sk.miband.navigator.core.spike.ThroughputResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpikeTest {
    @Test fun paddedMessageHasExactLength() {
        for (len in listOf(100, 1000, 4096)) {
            val m = SpikeMsg.echo(1, len)
            assertEquals(len, m.length)
            assertTrue(m.startsWith("{") && m.endsWith("\"}"))
        }
    }

    @Test fun sizeProbeFindsLimit() {
        val limit = 5000 // simulovaný náramok: prejde len správa ≤ 5000 znakov
        val p = SizeProbe(start = 256, precision = 64)
        var steps = 0
        while (true) {
            val s = p.next() ?: break
            p.report(s, s <= limit)
            steps++
        }
        assertTrue(p.okMax in (limit - 64)..limit, "okMax=${p.okMax}")
        assertTrue(steps < 20)
    }

    @Test fun statsAndVerdict() {
        val st = LatencyStats.of(listOf(100L, 120, 140, 160, 900), sent = 6)
        assertEquals(1, st.lost); assertEquals(140, st.p50); assertEquals(900, st.p90)
        val t = ThroughputResult(32768, 32768, 8, 8, phoneMs = 4000, bandMs = 3800)
        assertEquals(8.0, t.kbPerSec, 1e-9)
        val v = SpikeVerdict.recommend(maxMsgChars = 8192, kbPerSec = t.kbPerSec, pingP90 = 300)
        assertTrue(v[1].startsWith("Mapový režim s obmedzením"), v.toString())
    }
}
