package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CatalogPrintTest {
    @Test
    fun theSameAnswerPrintsTheSame() {
        val a = """{"movies":[[1,"A"]],"shows":[]}"""
        assertEquals(CatalogPrint.of(a), CatalogPrint.of(String(a.toCharArray())))
    }

    @Test
    fun aChangedAnswerPrintsDifferently() {
        val a = """{"movies":[[1,"A"]],"shows":[]}"""
        assertNotEquals(CatalogPrint.of(a), CatalogPrint.of(a.replace("A", "B")))
        assertNotEquals(CatalogPrint.of(a), CatalogPrint.of("$a "))
        // two swapped characters
        assertNotEquals(CatalogPrint.of("ab"), CatalogPrint.of("ba"))
    }
}
