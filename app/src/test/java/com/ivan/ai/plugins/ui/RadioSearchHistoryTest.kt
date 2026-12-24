package com.ivan.ai.plugins.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RadioSearchHistoryTest {
    @Test fun newQueriesDoNotErasePreviousSearches() {
        val history = RadioSearchHistory()
        history.remember("шансон")
        history.remember("попса")
        assertEquals(listOf("попса", "шансон"), history.items())
    }

    @Test fun duplicateQueriesMoveToFrontAndHistoryIsBounded() {
        val history = RadioSearchHistory(limit = 2)
        history.remember("шансон")
        history.remember("попса")
        history.remember("ШАНСОН")
        assertEquals(listOf("ШАНСОН", "попса"), history.items())
    }
}
