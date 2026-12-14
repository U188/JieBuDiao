package com.iduanju.jiebudiao.ui.category

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterSelectionTest {
    @Test fun singleRowsReplaceSelectionAndGenreIsAlwaysSingle() {
        assertEquals(listOf("b"), FilterSelection.toggle(listOf("a"), "b", multi = false))
        assertFalse(FilterSelection.isMulti(FilterSelection.MULTI, "genre"))
        assertTrue(FilterSelection.isMulti(FilterSelection.MULTI, "area"))
    }

    @Test fun multiRowsToggleAndEmptyClears() {
        assertEquals(listOf("a", "b"), FilterSelection.toggle(listOf("a"), "b", multi = true))
        assertEquals(listOf("b"), FilterSelection.toggle(listOf("a", "b"), "a", multi = true))
        assertEquals(emptyList<String>(), FilterSelection.toggle(listOf("a"), "", multi = true))
    }

    @Test fun requestContractIsFlattenedStableUniqueNonBlankIds() {
        assertEquals(listOf("a", "b", "z"), FilterSelection.flatten(mapOf("year" to listOf("z", "a"), "genre" to listOf("b", "a", ""))))
    }
}
