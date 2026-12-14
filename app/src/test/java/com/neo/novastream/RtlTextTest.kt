package com.neo.novastream

import com.neo.novastream.ui.isRtlText
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RtlTextTest {
    @Test fun arabicTitleIsRtl() {
        assertTrue("الشبيهان السوري".isRtlText())
        assertTrue("  الشبيهان".isRtlText())
    }
    @Test fun englishTitleIsLtr() {
        assertFalse("Stranger Things".isRtlText())
        assertFalse("".isRtlText())
        assertFalse("123".isRtlText())
    }
}
