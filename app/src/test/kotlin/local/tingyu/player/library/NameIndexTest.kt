package local.tingyu.player.library

import org.junit.Assert.*
import org.junit.Test

class NameIndexTest {
    @Test fun sixCategories() {
        assertEquals(6, Category.entries.size)
        assertEquals("C", NameIndex.initial("船子"))
        assertEquals("Z", NameIndex.initial("中文"))
        assertEquals("W", NameIndex.initial(" what"))
        assertEquals("#", NameIndex.initial("♪"))
    }
}
