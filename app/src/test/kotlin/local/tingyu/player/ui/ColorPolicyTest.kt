package local.tingyu.player.ui

import local.tingyu.player.ui.theme.*
import org.junit.Assert.*
import org.junit.Test

class ColorPolicyTest {
    @Test fun contrastFallback() {
        for (dark in listOf(false,true)) {
            val base = ColorPolicy.resolve(Appearance(mode = 2), null, dark)
            val s = Appearance(mode = 2, accent = 1)
            val colors = ColorPolicy.resolve(s,base.paper,dark)
            assertEquals(dark,colors.dark)
            assertEquals(base.blue,colors.blue)
            for (color in listOf(colors.ink,colors.blue,colors.muted)) {
                assertTrue(ColorPolicy.contrast(color, colors.paper) >= 4.5)
                assertTrue(ColorPolicy.contrast(color, colors.panel) >= 4.5)
            }
            assertTrue(ColorPolicy.contrast(colors.rose, colors.paper) >= 3.0)
        }
        assertEquals(21.0,ColorPolicy.contrast(-1,0xff000000.toInt()),0.001)
        assertEquals(0xff733290.toInt(),ColorPolicy.resolve(Appearance(accent = 2,custom = 0xff733290.toInt()),null,false).blue)
    }
}
