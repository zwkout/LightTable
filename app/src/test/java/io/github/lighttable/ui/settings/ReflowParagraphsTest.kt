package io.github.lighttable.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ReflowParagraphsTest {
    @Test
    fun joinsWrappedLinesAndDropsRules() {
        val text = "Copyright 2020\r\n\r\n----------\r\nSIL OPEN FONT LICENSE\r\n----------\r\n\r\nPREAMBLE\nThe goals of the\n   Open Font License\n\n\n  1. Grant of\n     license.\n"
        assertEquals(
            listOf("Copyright 2020", "SIL OPEN FONT LICENSE", "PREAMBLE", "The goals of the Open Font License", "1. Grant of license."),
            reflowParagraphs(text),
        )
    }
}
