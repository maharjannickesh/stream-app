package com.nickesh.streamapp.data

import com.nickesh.streamapp.services.SearchViewModel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecentSearchStoreTest {
    private val dir = Files.createTempDirectory("recents").toFile()
    private val file = File(dir, "recent_searches.json")
    private val store = RecentSearchStore(file)

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun aNewSearchGoesToTheFront() {
        assertEquals(listOf("b", "a"), updatedRecents(listOf("a"), "b"))
    }

    @Test
    fun aRepeatMovesToTheFrontWhateverItsCase() {
        assertEquals(listOf("A", "b"), updatedRecents(listOf("b", "a"), "A"))
    }

    @Test
    fun blankIsIgnoredAndTextIsTrimmed() {
        assertEquals(listOf("a"), updatedRecents(listOf("a"), "   "))
        assertEquals(listOf("b", "a"), updatedRecents(listOf("a"), "  b "))
    }

    @Test
    fun theListIsCapped() {
        val five = List(5) { "q$it" }
        assertEquals(listOf("new", "q0", "q1", "q2", "q3"), updatedRecents(five, "new"))
    }

    @Test
    fun eachKindKeepsItsOwnListAcrossReloads() {
        store.add(Kind.MOVIE, "dune")
        store.add(Kind.MOVIE, "heat")
        store.add(Kind.SERIES, "lost")
        store.add(Kind.SERIES, "dark")
        store.remove(Kind.MOVIE, "dune")

        val reloaded = RecentSearchStore(file)
        assertEquals(listOf("heat"), reloaded.recent(Kind.MOVIE))
        assertEquals(listOf("dark", "lost"), reloaded.recent(Kind.SERIES))

        reloaded.clear(Kind.SERIES)
        assertEquals(emptyList<String>(), RecentSearchStore(file).recent(Kind.SERIES))
        assertEquals(listOf("heat"), RecentSearchStore(file).recent(Kind.MOVIE))
    }

    @Test
    fun aMissingOrCorruptFileReadsAsEmptyAndCanBeWrittenOver() {
        assertEquals(emptyList<String>(), store.recent(Kind.MOVIE))
        file.writeText("{not json")
        assertEquals(emptyList<String>(), store.recent(Kind.MOVIE))
        store.add(Kind.MOVIE, "dune")
        assertEquals(listOf("dune"), store.recent(Kind.MOVIE))
    }

    @Test
    fun anUnwritableFileDoesNotThrow() {
        val unwritable = RecentSearchStore(File(dir, "no/such/dir/recents.json"))
        unwritable.add(Kind.MOVIE, "dune")
        assertEquals(emptyList<String>(), unwritable.recent(Kind.MOVIE))
    }

    @Test
    fun theViewModelKeepsOnlySearchesThatFoundSomething() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            runTest(dispatcher) {
                store.add(Kind.MOVIE, "heat")
                val found = PlayableTitle(
                    TitleSummary(1, Kind.MOVIE, "Dune", null, null, null, emptyList(), null, null),
                    emptyList(),
                )
                val vm = SearchViewModel(
                    Kind.MOVIE,
                    { _, query, _ -> (if (query == "zzzz") emptyList() else listOf(found)) to false },
                    recents = store,
                )
                assertEquals(listOf("heat"), vm.recent.value)

                vm.onQuery("zzzz")
                advanceUntilIdle()
                vm.commit()
                assertEquals(listOf("heat"), vm.recent.value)

                // One letter is a search on the way to another.
                vm.onQuery(" d ")
                advanceUntilIdle()
                vm.commit()
                assertEquals(listOf("heat"), vm.recent.value)

                AdultGate.reveal()
                vm.onQuery("hidden")
                advanceUntilIdle()
                vm.commit()
                assertEquals(listOf("heat"), vm.recent.value)
                AdultGate.hide()

                vm.onQuery(" dune ")
                advanceUntilIdle()
                vm.commit()
                assertEquals(listOf("dune", "heat"), vm.recent.value)

                vm.removeRecent("heat")
                assertEquals(listOf("dune"), vm.recent.value)
                vm.clearRecents()
                assertEquals(emptyList<String>(), vm.recent.value)
                assertEquals(emptyList<String>(), store.recent(Kind.MOVIE))
            }
        } finally {
            AdultGate.hide()
            Dispatchers.resetMain()
        }
    }
}
