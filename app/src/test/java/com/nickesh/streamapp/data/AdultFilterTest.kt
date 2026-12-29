package com.nickesh.streamapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultFilterTest {
    @Test
    fun adultNamesAreRecognisedWhateverTheCase() {
        listOf("XXX Movies", "FR - XXX", "Playboy TV", "uk - xxx", "For Adult").forEach {
            assertTrue(it, AdultFilter.isAdult(it))
        }
    }

    @Test
    fun ordinaryNamesAreNot() {
        // The keywords count only as whole words.
        listOf("Action", "Documentary", "Sussex", "Essex TV", "").forEach {
            assertFalse(it, AdultFilter.isAdult(it))
        }
    }

    @Test
    fun thePhrasesMatchHoweverTheyAreSpacedAndCased() {
        assertEquals(AdultToggle.REVEAL, AdultFilter.matchPhrase("i love boobies"))
        assertEquals(AdultToggle.REVEAL, AdultFilter.matchPhrase(" I Love  Boobies "))
        assertEquals(AdultToggle.HIDE, AdultFilter.matchPhrase("i hate boobies"))
    }

    @Test
    fun anythingElseIsAnOrdinarySearch() {
        assertNull(AdultFilter.matchPhrase("batman"))
        assertNull(AdultFilter.matchPhrase("i love boobies movie"))
        assertNull(AdultFilter.matchPhrase("iloveboobies"))
        assertNull(AdultFilter.matchPhrase(""))
    }
}
