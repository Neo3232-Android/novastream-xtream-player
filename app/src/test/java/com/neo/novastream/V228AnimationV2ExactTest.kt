package com.neo.novastream

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.228: exact Animation v2 (v1.2.181/v1.2.186) restored. */
class V228AnimationV2ExactTest {
    private fun read(path: String): String =
        listOf(File(path), File("../$path")).first { it.exists() }
            .readText()

    @Test fun bounceStartsOnComposeNoFirstVisibleGate() {
        val c = read(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsAnimation.kt",
        )
        assertFalse(c.contains("onFirstVisible"))
        assertFalse(c.contains("onGloballyPositioned"))
        assertTrue(c.contains("LaunchedEffect(motionKey, entranceGate)"))
        assertTrue(c.contains("dampingRatio = 0.42f"))
        assertTrue(c.contains("stiffness = 240f"))
        assertTrue(c.contains("translationY = rest * 190f"))
        assertTrue(c.contains("rotationZ = rest * -8f"))
        // Whole card: motion layer before caller clip/border.
        assertTrue(c.contains(".then(modifier)"))
    }

    @Test fun masonryCardsUseBaselineIndexMinusOne() {
        val s = read(
            "app/src/main/java/com/neo/novastream/ui/" +
                "BrowseScreen.kt",
        )
        assertTrue(s.contains("browseCard(item, -1, true)"))
    }
}
