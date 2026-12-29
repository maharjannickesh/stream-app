package com.nickesh.streamapp.live

import androidx.lifecycle.ViewModelStore
import com.nickesh.streamapp.data.AdultGate
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.ContentSection
import com.nickesh.streamapp.data.NowPlaying
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.data.SavedChannel
import com.nickesh.streamapp.services.RefreshOutcome
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private var loads = 0

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        AdultGate.hide()
        Dispatchers.resetMain()
    }

    private val channel = Channel(1, "Sky Sports", null, null, "7", "UK", false)

    private val home = LiveHome(
        listOf(ContentSection("Sports", listOf(channel))),
        listOf(Region("UK", "United Kingdom", 1, null)),
    )

    private fun viewModel(load: suspend () -> LiveHome = { home }) =
        LiveViewModel(load = { loads++; load() }, io = dispatcher)

    @Test
    fun loadedHomeIsReady() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals(LiveLoad.Loading, vm.state.value)
        runCurrent()
        assertEquals(LiveLoad.Ready(home), vm.state.value)
    }

    @Test
    fun focusUpdatesAndClears() = runTest(dispatcher) {
        val vm = viewModel()
        assertNull(vm.focused.value)
        vm.onFocus(channel)
        assertEquals(channel, vm.focused.value)
        vm.onFocus(null)
        assertNull(vm.focused.value)
    }

    @Test
    fun throwingLoadIsFailedWithoutTheExceptionMessage() = runTest(dispatcher) {
        val vm = viewModel { error("http://provider.example/secret") }
        runCurrent()
        assertEquals(LiveLoad.Failed, vm.state.value)
    }

    @Test
    fun emptyHomeIsFailed() = runTest(dispatcher) {
        val vm = viewModel { LiveHome(emptyList(), emptyList()) }
        runCurrent()
        assertTrue(vm.state.value is LiveLoad.Failed)
    }

    @Test
    fun retryLoadsAgain() = runTest(dispatcher) {
        var fail = true
        val vm = viewModel { if (fail) error("offline") else home }
        runCurrent()
        fail = false
        vm.retry()
        assertEquals(LiveLoad.Loading, vm.state.value)
        runCurrent()
        assertEquals(2, loads)
        assertEquals(LiveLoad.Ready(home), vm.state.value)
    }

    private val guided = Channel(2, "BBC One", null, "bbc1.uk", "7", "UK", false)
    private val other = Channel(3, "ITV", null, "itv.uk", "7", "UK", false)
    private val unguided = Channel(4, "Kantipur", null, "  ", "9", "NEPAL", false)

    private val epgAsked = mutableListOf<Int>()
    private val backdropAsked = mutableListOf<String>()

    private fun programme(ch: Channel) = NowPlaying("Show ${ch.streamId}", "Later", 0, 3600)

    /** Like the repository, asks nothing of the guide for a channel that is not in it. */
    private fun enriching(
        guide: suspend (Channel) -> NowPlaying? = { ch ->
            if (ch.epgChannelId.isNullOrBlank()) null else programme(ch)
        },
        art: suspend (String) -> String? = { "http://img/$it" },
    ) = LiveViewModel(
        load = { home },
        nowPlayingOf = { epgAsked += it.streamId; guide(it) },
        backdropOf = { backdropAsked += it; art(it) },
        io = dispatcher,
    )

    @Test
    fun focusEnrichesAfterTheDebounceGuideThenBackdrop() = runTest(dispatcher) {
        val art = CompletableDeferred<String>()
        val vm = enriching(art = { art.await() })
        vm.onFocus(guided)
        advanceTimeBy(299)
        runCurrent()
        assertTrue(epgAsked.isEmpty())
        assertNull(vm.nowPlaying.value)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(programme(guided), vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)

        art.complete("http://img/show")
        runCurrent()
        assertEquals("http://img/show", vm.heroBackdrop.value)
        assertEquals(listOf("Show 2"), backdropAsked)
    }

    @Test
    fun aChannelNotInTheGuideAsksForNoBackdrop() = runTest(dispatcher) {
        val vm = enriching()
        vm.onFocus(unguided)
        advanceUntilIdle()
        assertNull(vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)
        assertEquals(0, backdropAsked.size)
    }

    @Test
    fun refocusClearsAtOnceAndOnlyTheLastFocusIsAsked() = runTest(dispatcher) {
        val vm = enriching()
        vm.onFocus(guided)
        advanceUntilIdle()
        vm.onFocus(other)
        assertNull(vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)

        advanceTimeBy(100)
        vm.onFocus(guided)
        advanceTimeBy(100)
        vm.onFocus(other)
        advanceUntilIdle()
        assertEquals(listOf(2, 3), epgAsked)
        assertEquals(programme(other), vm.nowPlaying.value)
        assertEquals("http://img/Show 3", vm.heroBackdrop.value)
    }

    @Test
    fun aLateAnswerForAnOldFocusIsDropped() = runTest(dispatcher) {
        val late = CompletableDeferred<Unit>()
        val vm = enriching(guide = { ch ->
            // Deaf to cancellation, so the old result does arrive.
            if (ch == guided) withContext(NonCancellable) { late.await() }
            programme(ch)
        })
        vm.onFocus(guided)
        advanceUntilIdle()
        vm.onFocus(other)
        advanceUntilIdle()
        late.complete(Unit)
        advanceUntilIdle()
        assertEquals(programme(other), vm.nowPlaying.value)
        assertEquals("http://img/Show 3", vm.heroBackdrop.value)
        assertEquals(listOf("Show 3"), backdropAsked)
    }

    @Test
    fun losingFocusCancelsAndClears() = runTest(dispatcher) {
        val vm = enriching()
        vm.onFocus(guided)
        advanceTimeBy(100)
        vm.onFocus(null)
        advanceUntilIdle()
        assertTrue(epgAsked.isEmpty())
        assertNull(vm.nowPlaying.value)
    }

    @Test
    fun aThrownLookupLeavesNothing() = runTest(dispatcher) {
        val vm = enriching(art = { error("http://provider.example/secret") })
        vm.onFocus(guided)
        advanceUntilIdle()
        assertEquals(programme(guided), vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)
    }

    @Test
    fun retryClearsFocusAndEnrichment() = runTest(dispatcher) {
        val vm = enriching()
        runCurrent()
        vm.onFocus(guided)
        advanceUntilIdle()
        vm.retry()
        assertNull(vm.focused.value)
        assertNull(vm.nowPlaying.value)
        assertNull(vm.heroBackdrop.value)
    }

    private val favorited = mutableListOf<SavedChannel>()
    private val watched = mutableListOf<SavedChannel>()

    private fun saved(ch: Channel, logo: String? = ch.logoUrl) =
        SavedChannel(ch.streamId, ch.name, logo, ch.epgChannelId, ch.region, ch.categoryId)

    /** Stores held in memory. [toggle] can be made to fail silently, as a full disk would. */
    private fun shelved(
        toggle: (SavedChannel) -> Unit = { ch ->
            if (!favorited.removeAll { it.streamId == ch.streamId }) favorited += ch
        },
    ) = LiveViewModel(
        load = { home },
        loadFavorites = { favorited.toList() },
        loadRecents = { watched.toList() },
        toggleFavorite = { toggle(it) },
        isFavorite = { id -> favorited.any { it.streamId == id } },
        recordRecent = { watched.add(0, it) },
        isSecretUrl = { "provider.example" in it },
        io = dispatcher,
    )

    @Test
    fun initLoadsFavoritesAndRecents() = runTest(dispatcher) {
        favorited += saved(guided)
        watched += saved(other)
        val vm = shelved()
        runCurrent()
        assertEquals(listOf(saved(guided)), vm.favorites.value)
        assertEquals(listOf(saved(other)), vm.recents.value)
    }

    @Test
    fun toggleShowsWhatTheStoreThenHolds() = runTest(dispatcher) {
        val vm = shelved()
        vm.onFocus(guided)
        runCurrent()

        vm.onToggleFavorite(guided)
        runCurrent()
        assertEquals(listOf(saved(guided)), vm.favorites.value)
        assertTrue(vm.heroFavorite.value)

        vm.onToggleFavorite(guided)
        runCurrent()
        assertTrue(vm.favorites.value.isEmpty())
        assertFalse(vm.heroFavorite.value)
    }

    @Test
    fun aToggleThatDidNotStickChangesNothing() = runTest(dispatcher) {
        val asked = mutableListOf<SavedChannel>()
        val vm = shelved(toggle = { asked += it })
        vm.onFocus(guided)
        vm.onToggleFavorite(guided)
        assertFalse(vm.heroFavorite.value)
        runCurrent()
        assertEquals(listOf(saved(guided)), asked)
        assertTrue(vm.favorites.value.isEmpty())
        assertFalse(vm.heroFavorite.value)
    }

    @Test
    fun playingRecordsARecent() = runTest(dispatcher) {
        val vm = shelved()
        runCurrent()
        vm.onPlayed(guided)
        vm.onPlayed(other)
        runCurrent()
        assertEquals(listOf(saved(other), saved(guided)), vm.recents.value)
    }

    // What the landing, a country page and a "See all" grid all play through.
    @Test
    fun playStartsTheChannelAndRecordsARecent() = runTest(dispatcher) {
        val vm = shelved()
        runCurrent()
        val started = mutableListOf<Channel>()
        vm.play(guided) { started += it }
        assertEquals(listOf(guided), started)
        runCurrent()
        assertEquals(listOf(saved(guided)), vm.recents.value)
    }

    @Test
    fun refreshShowsWhatAnotherViewModelStored() = runTest(dispatcher) {
        val vm = shelved()
        runCurrent()
        favorited += saved(guided)
        watched += saved(other)
        vm.refreshShelves()
        runCurrent()
        assertEquals(listOf(saved(guided)), vm.favorites.value)
        assertEquals(listOf(saved(other)), vm.recents.value)
    }

    @Test
    fun aLogoOnTheProviderIsNotSaved() = runTest(dispatcher) {
        val leaking = guided.copy(logoUrl = "http://provider.example/logo.png")
        val safe = other.copy(logoUrl = "http://img.example/logo.png")
        val vm = shelved()
        vm.onToggleFavorite(leaking)
        vm.onPlayed(leaking)
        vm.onPlayed(safe)
        runCurrent()
        assertEquals(listOf(saved(leaking, logo = null)), vm.favorites.value)
        assertEquals(listOf(saved(safe), saved(leaking, logo = null)), vm.recents.value)
    }

    @Test
    fun heroFavoriteFollowsFocus() = runTest(dispatcher) {
        favorited += saved(guided)
        val vm = shelved()
        vm.onFocus(guided)
        runCurrent()
        assertTrue(vm.heroFavorite.value)

        // At once, so one channel's star never shows beside another's name.
        vm.onFocus(other)
        assertFalse(vm.heroFavorite.value)
        runCurrent()
        assertFalse(vm.heroFavorite.value)

        vm.onFocus(guided)
        runCurrent()
        assertTrue(vm.heroFavorite.value)
        vm.onFocus(null)
        assertFalse(vm.heroFavorite.value)
    }

    private val added = Channel(9, "PPV 1", null, null, "7", "UK", false)

    private fun homeOf(vararg channels: Channel) = home.copy(
        sections = listOf(ContentSection("Sports", channels.toList())),
    )

    private var refreshes = 0
    private var invalidations = 0

    private fun refreshing(
        cached: Boolean = false,
        load: suspend () -> LiveHome = { home },
        refresh: suspend () -> LiveHome = { home },
        invalidate: suspend (Long) -> Unit = {},
        mark: () -> Long = { 0L },
    ) = LiveViewModel(
        load = load,
        invalidationMark = mark,
        invalidate = { invalidations++; invalidate(it) },
        refreshHome = { refreshes++; refresh() },
        isCached = { cached },
        io = dispatcher,
    )

    private fun TestScope.outcomes(vm: LiveViewModel): List<RefreshOutcome> {
        val seen = mutableListOf<RefreshOutcome>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.refreshResult.collect { seen += it }
        }
        return seen
    }

    private fun ready(vm: LiveViewModel) = (vm.state.value as LiveLoad.Ready).home

    @Test
    fun aCachedLandingShowsAtOnceAndIsThenRevalidated() = runTest(dispatcher) {
        val gate = CompletableDeferred<LiveHome>()
        val vm = refreshing(cached = true, refresh = { gate.await() })
        val seen = outcomes(vm)
        runCurrent()
        assertEquals(LiveLoad.Ready(home), vm.state.value)
        assertEquals(1, refreshes)
        // Nobody asked, so nothing spins and nothing is reported.
        assertFalse(vm.refreshing.value)

        gate.complete(homeOf(channel, added))
        runCurrent()
        assertEquals(homeOf(channel, added), ready(vm))
        assertTrue(seen.isEmpty())
        // Only a refresh that was asked for makes the other pages fetch again.
        assertEquals(0, invalidations)
    }

    @Test
    fun aColdLoadIsNotFetchedTwiceButTheNextOpenRevalidates() = runTest(dispatcher) {
        val vm = refreshing()
        // The screen opens while the first load is still under way.
        vm.revalidate()
        runCurrent()
        assertEquals(0, refreshes)

        vm.revalidate()
        runCurrent()
        assertEquals(1, refreshes)
    }

    @Test
    fun aRefreshWithAnotherSetOfChannelsIsUpdated() = runTest(dispatcher) {
        val vm = refreshing(refresh = { homeOf(channel, added) })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        assertTrue(vm.refreshing.value)
        runCurrent()
        assertEquals(listOf(RefreshOutcome.UPDATED), seen)
        assertEquals(homeOf(channel, added), ready(vm))
        assertFalse(vm.refreshing.value)
    }

    @Test
    // The landing is only a sample, so its sameness says nothing of the pages under it.
    fun aRefreshWithTheSameChannelsIsStillUpdated() = runTest(dispatcher) {
        val renamed = homeOf(channel.copy(name = "Sky Sports HD"))
        val vm = refreshing(refresh = { renamed })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(listOf(RefreshOutcome.UPDATED), seen)
        assertEquals(1, invalidations)
        // The new name still shows.
        assertEquals(renamed, ready(vm))
    }

    @Test
    fun aFailedRefreshKeepsWhatIsOnScreen() = runTest(dispatcher) {
        val vm = refreshing(refresh = { error("http://provider.example/secret") })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(listOf(RefreshOutcome.FAILED), seen)
        assertEquals(LiveLoad.Ready(home), vm.state.value)
        assertFalse(vm.refreshing.value)
    }

    @Test
    fun anEmptyOrPartialRefreshDoesNotReplaceTheLanding() = runTest(dispatcher) {
        val news = ContentSection("News", listOf(added))
        val whole = home.copy(sections = home.sections + news)
        var next = LiveHome(emptyList(), emptyList())
        val vm = refreshing(load = { whole }, refresh = { next })
        val seen = outcomes(vm)
        runCurrent()

        for (partial in listOf(next, home, whole.copy(countries = emptyList()))) {
            next = partial
            vm.refresh()
            runCurrent()
            assertEquals(LiveLoad.Ready(whole), vm.state.value)
        }
        assertEquals(List(3) { RefreshOutcome.FAILED }, seen)
        assertEquals(0, invalidations)
    }

    @Test
    fun aRefreshRecoversAFailedLanding() = runTest(dispatcher) {
        val vm = refreshing(load = { error("offline") })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(LiveLoad.Ready(home), vm.state.value)
        assertEquals(listOf(RefreshOutcome.UPDATED), seen)
    }

    @Test
    fun askingWhileARevalidationRunsSharesItAndReports() = runTest(dispatcher) {
        val gate = CompletableDeferred<LiveHome>()
        val vm = refreshing(cached = true, refresh = { gate.await() })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        vm.refresh()
        assertTrue(vm.refreshing.value)
        gate.complete(home)
        runCurrent()
        assertEquals(1, refreshes)
        assertEquals(1, invalidations)
        assertEquals(listOf(RefreshOutcome.UPDATED), seen)
        assertFalse(vm.refreshing.value)
    }

    @Test
    fun aRefreshThatOutlivesTheViewModelChangesNothing() = runTest(dispatcher) {
        val late = CompletableDeferred<Unit>()
        val vm = refreshing(refresh = {
            // Deaf to cancellation, so the result does arrive.
            withContext(NonCancellable) { late.await() }
            homeOf(added)
        })
        val store = ViewModelStore()
        store.put("live", vm)
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        store.clear()
        late.complete(Unit)
        advanceUntilIdle()
        assertEquals(LiveLoad.Ready(home), vm.state.value)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun theLandingStaysUpWhileTheOtherPagesAreInvalidated() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val vm = refreshing(invalidate = { gate.await() })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(LiveLoad.Ready(home), vm.state.value)
        assertTrue(vm.refreshing.value)
        assertTrue(seen.isEmpty())

        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(RefreshOutcome.UPDATED), seen)
        assertFalse(vm.refreshing.value)
    }

    @Test
    fun aRefreshThatCannotInvalidateIsFailed() = runTest(dispatcher) {
        val vm = refreshing(invalidate = { throw IOException("disk") })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(listOf(RefreshOutcome.FAILED), seen)
        assertFalse(vm.refreshing.value)
    }

    @Test
    fun theInvalidationIsAsOfBeforeTheLandingWasFetched() = runTest(dispatcher) {
        var clock = 100L
        var since = 0L
        val vm = refreshing(
            refresh = { clock += 50; home },
            invalidate = { since = it },
            mark = { clock },
        )
        runCurrent()
        vm.refresh()
        runCurrent()
        assertEquals(100L, since)
    }

    private val adult = Channel(8, "Playboy TV", null, null, "7", "UK", false)

    private fun gatedHome() = if (AdultGate.unlocked.value) homeOf(channel, adult) else home

    @Test
    fun aGateChangeReloadsTheLandingWithoutRefreshing() = runTest(dispatcher) {
        val vm = refreshing(cached = true, load = { gatedHome() }, refresh = { gatedHome() })
        runCurrent()
        assertEquals(1, refreshes)

        AdultGate.reveal()
        runCurrent()
        assertEquals(homeOf(channel, adult), ready(vm))
        vm.onFocus(adult)

        AdultGate.hide()
        // Nothing revealed stays up while the reload runs.
        runCurrent()
        assertEquals(home, ready(vm))
        assertNull(vm.focused.value)
        assertEquals(1, refreshes)
    }

    @Test
    fun hidingClearsTheLandingBeforeTheReloadAnswers() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        AdultGate.reveal()
        var loaded = 0
        val vm = refreshing(load = { if (++loaded > 1) gate.await(); gatedHome() })
        runCurrent()

        AdultGate.hide()
        runCurrent()
        assertEquals(LiveLoad.Loading, vm.state.value)

        gate.complete(Unit)
        runCurrent()
        assertEquals(home, ready(vm))
    }

    @Test
    fun aRefreshAskedForStillReportsAfterAGateChange() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val vm = refreshing(refresh = { gate.await(); gatedHome() })
        val seen = outcomes(vm)
        runCurrent()
        vm.refresh()
        runCurrent()

        AdultGate.reveal()
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(RefreshOutcome.UPDATED), seen)
        assertFalse(vm.refreshing.value)
        assertEquals(homeOf(channel, adult), ready(vm))
    }

    @Test
    fun savedRailsHideAdultNamesAndCategoriesUntilRevealed() = runTest(dispatcher) {
        val byName = saved(adult)
        val byCategory = saved(guided.copy(categoryId = "99"))
        val clean = saved(other)
        val stored = listOf(byName, byCategory, clean)
        val vm = LiveViewModel(
            load = { home },
            loadFavorites = { stored },
            loadRecents = { stored },
            adultCategories = { setOf("99") },
            io = dispatcher,
        )
        runCurrent()
        assertEquals(listOf(clean), vm.favorites.value)
        assertEquals(listOf(clean), vm.recents.value)

        AdultGate.reveal()
        runCurrent()
        assertEquals(stored, vm.favorites.value)
        assertEquals(stored, vm.recents.value)

        AdultGate.hide()
        runCurrent()
        assertEquals(listOf(clean), vm.favorites.value)
        assertEquals(listOf(clean), vm.recents.value)
    }

    private val inAdultCategory get() = saved(guided.copy(categoryId = "99"))
    private var categoriesDown = false

    private fun railed(load: suspend () -> LiveHome = { home }) = LiveViewModel(
        load = load,
        loadFavorites = { listOf(inAdultCategory, saved(other)) },
        loadRecents = { listOf(inAdultCategory, saved(other)) },
        adultCategories = { if (categoriesDown) throw IOException("offline") else setOf("99") },
        io = dispatcher,
    )

    private fun assertRails(vm: LiveViewModel, expected: List<SavedChannel>) {
        assertEquals(expected, vm.favorites.value)
        assertEquals(expected, vm.recents.value)
    }

    @Test
    fun aFailedCategoryLoadKeepsHidingWhatWasHidden() = runTest(dispatcher) {
        val vm = railed()
        runCurrent()
        categoriesDown = true
        vm.refreshShelves()
        runCurrent()
        assertRails(vm, listOf(saved(other)))
    }

    @Test
    fun hidingFiltersByCategoryBeforeAnythingIsReadAgain() = runTest(dispatcher) {
        AdultGate.reveal()
        val vm = railed()
        runCurrent()
        assertRails(vm, listOf(inAdultCategory, saved(other)))

        categoriesDown = true
        val seen = mutableListOf<List<SavedChannel>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.favorites.collect { seen += it }
        }
        AdultGate.hide()
        runCurrent()
        assertRails(vm, listOf(saved(other)))
        assertEquals(listOf(listOf(inAdultCategory, saved(other)), listOf(saved(other))), seen)
    }

    @Test
    fun withTheHiddenCategoriesNeverKnownNothingSavedShowsUntilTheyAre() = runTest(dispatcher) {
        categoriesDown = true
        var down = true
        val vm = railed(load = { if (down) error("offline") else home })
        runCurrent()
        assertRails(vm, emptyList())

        categoriesDown = false
        down = false
        vm.retry()
        runCurrent()
        assertRails(vm, listOf(saved(other)))
    }

    @Test
    fun openNothingIsHiddenThoughTheCategoriesCannotBeRead() = runTest(dispatcher) {
        AdultGate.reveal()
        categoriesDown = true
        val vm = railed()
        runCurrent()
        assertRails(vm, listOf(inAdultCategory, saved(other)))
    }
}
