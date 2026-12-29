package com.nickesh.streamapp.title

import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderEntry
import com.nickesh.streamapp.data.ProviderEpisode
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.player.PlayerSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TitleViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun series(id: Int, language: String) =
        ProviderEntry(id, Kind.SERIES, "Show $language", 7, null, null, null, language)

    private fun episode(id: Int, number: Int) = ProviderEpisode(id, 1, number, "E$number", "mkv")

    private val asked = mutableListOf<Int>()

    private val summary =
        TitleSummary(7, Kind.SERIES, "Show", null, null, null, emptyList(), null, null)

    private fun viewModel(
        sources: List<ProviderEntry>,
        episodes: Map<Int, Map<Int, List<ProviderEpisode>>>,
    ) = TitleViewModel(
        PlayableTitle(summary, sources),
        loadDetails = { _, _ -> TitleDetails(summary, null, null, null, null, emptyList()) },
        loadSeason = { _, _ -> emptyList() },
        loadEpisodes = { id -> asked += id; episodes[id].orEmpty() },
        movieUrl = { "movie/${it.id}" },
        episodeUrl = { "episode/${it.id}" },
    )

    @Test
    fun anEpisodeHasOneSourcePerCopyOfTheSeriesThatCarriesIt() = runTest(dispatcher) {
        val vm = viewModel(
            listOf(series(1, "EN"), series(2, "FR"), series(3, "DE"), series(4, "ES")),
            mapOf(
                1 to mapOf(1 to listOf(episode(10, 1), episode(11, 2))),
                2 to mapOf(1 to listOf(episode(20, 1), episode(21, 2))),
                // Does not have the second episode. The fourth copy has none.
                3 to mapOf(1 to listOf(episode(30, 1))),
            ),
        )
        vm.load()
        advanceUntilIdle()

        assertEquals(
            listOf(PlayerSource("EN", "episode/11"), PlayerSource("FR", "episode/21")),
            vm.episodeSources(episode(11, 2)),
        )
        assertEquals(listOf(1, 2, 3, 4), asked)
    }

    @Test
    fun aCopyWithoutEpisodesStillLetsTheOneThatPlaysBeListed() = runTest(dispatcher) {
        val vm = viewModel(
            listOf(series(1, "EN"), series(2, "FR")),
            mapOf(1 to emptyMap(), 2 to mapOf(1 to listOf(episode(20, 1)))),
        )
        vm.load()
        advanceUntilIdle()

        assertEquals(listOf(PlayerSource("FR", "episode/20")), vm.episodeSources(episode(20, 1)))
        // An empty answer is kept, not asked for again.
        assertEquals(listOf(1, 2), asked)
    }

    @Test
    fun onlySoManyCopiesAreAskedForEpisodes() = runTest(dispatcher) {
        val ids = 1..20
        val vm = viewModel(
            ids.map { series(it, "L$it") },
            ids.associateWith { mapOf(1 to listOf(episode(it * 10, 1))) },
        )
        vm.load()
        advanceUntilIdle()

        assertEquals((1..8).toList(), asked)
    }
}
