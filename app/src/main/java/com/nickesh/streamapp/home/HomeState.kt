package com.nickesh.streamapp.home

/** [CONTINUE] is the Continue Watching row, [WATCHLIST] My Watchlist, [ROW] Most Popular. */
enum class Zone { MENU, SLIDESHOW, CONTINUE, WATCHLIST, ROW }

data class HomeState(
    val slideCount: Int,
    val popularCount: Int,
    val zone: Zone,
    val slide: Int = 0,
    val thumb: Int = 0,
    /** When the current dwell started; null outside the row and after ClosePanel or Resume. */
    val thumbFocusedAtMs: Long? = null,
    val panelOpen: Boolean = false,
    /** The thumbnail closed with Back or returned to; it does not dwell again until focus moves on. */
    val dismissedThumb: Int? = null,
    val lastAdvanceMs: Long = 0,
    /** The system's animations are off, so the slideshow only moves when asked to. */
    val reduceMotion: Boolean = false,
    /** A card's menu is up, so nothing dwells. */
    val menuOpen: Boolean = false,
)

sealed interface HomeEvent {
    data class Tick(val nowMs: Long) : HomeEvent
    data class Focus(val zone: Zone, val thumb: Int = 0, val nowMs: Long) : HomeEvent
    data class SlideStep(val delta: Int, val nowMs: Long) : HomeEvent
    object ClosePanel : HomeEvent
    /** A card's menu opened or closed over the screen. */
    data class MenuOpen(val open: Boolean) : HomeEvent
    /** Ticking starts again after a gap, so time spent away must not count. */
    data class Resume(val nowMs: Long) : HomeEvent
    /** The titles were replaced; [slide] and [thumb] are where the focus belongs in the new ones. */
    data class Rebind(
        val slideCount: Int,
        val popularCount: Int,
        val slide: Int,
        val thumb: Int,
        val nowMs: Long,
    ) : HomeEvent
}

const val DWELL_MS = 3000L
const val ADVANCE_MS = 8000L

fun initialHomeState(
    slideCount: Int,
    popularCount: Int,
    nowMs: Long,
    reduceMotion: Boolean = false,
): HomeState {
    val zone = if (slideCount > 0) Zone.SLIDESHOW else Zone.ROW
    return HomeState(
        slideCount = slideCount,
        popularCount = popularCount,
        zone = zone,
        thumbFocusedAtMs = nowMs.takeIf { zone == Zone.ROW && popularCount > 0 },
        lastAdvanceMs = nowMs,
        reduceMotion = reduceMotion,
    )
}

fun reduce(s: HomeState, e: HomeEvent): HomeState = when (e) {
    is HomeEvent.Tick -> s.dwell(e.nowMs).advance(e.nowMs)
    is HomeEvent.Focus -> s.focus(e)
    is HomeEvent.SlideStep ->
        if (s.slideCount == 0) s
        else s.copy(slide = (s.slide + e.delta).mod(s.slideCount), lastAdvanceMs = e.nowMs)
    // The dwell starts over once the menu has gone.
    is HomeEvent.MenuOpen ->
        s.copy(menuOpen = e.open, thumbFocusedAtMs = s.thumbFocusedAtMs.takeUnless { e.open })
    HomeEvent.ClosePanel ->
        s.copy(zone = Zone.ROW, panelOpen = false, thumbFocusedAtMs = null, dismissedThumb = s.thumb)
    // Coming back shows the clean grid: the poster left on does not dwell again until focus moves on.
    is HomeEvent.Resume ->
        s.copy(
            lastAdvanceMs = e.nowMs,
            panelOpen = false,
            thumbFocusedAtMs = null,
            dismissedThumb = if (s.zone == Zone.ROW) s.thumb else s.dismissedThumb,
        )
    is HomeEvent.Rebind -> s.rebind(e)
}

val HomeState.dwellProgress: (nowMs: Long) -> Float
    get() = { nowMs ->
        val since = thumbFocusedAtMs
        if (zone != Zone.ROW || panelOpen || since == null) 0f
        else ((nowMs - since).toFloat() / DWELL_MS).coerceIn(0f, 1f)
    }

private fun HomeState.dwell(nowMs: Long): HomeState {
    if (zone != Zone.ROW || panelOpen || menuOpen || popularCount == 0) return this
    val since = thumbFocusedAtMs
        ?: return if (dismissedThumb == thumb) this else copy(thumbFocusedAtMs = nowMs)
    return if (nowMs - since >= DWELL_MS) copy(panelOpen = true) else this
}

private fun HomeState.advance(nowMs: Long): HomeState = when {
    reduceMotion -> this
    // Paused: keep the timer current so closing the panel gives the slide a full interval.
    panelOpen -> copy(lastAdvanceMs = nowMs)
    slideCount > 0 && nowMs - lastAdvanceMs >= ADVANCE_MS ->
        copy(slide = (slide + 1).mod(slideCount), lastAdvanceMs = nowMs)
    else -> this
}

private fun HomeState.rebind(e: HomeEvent.Rebind): HomeState {
    val inRow = zone == Zone.ROW && e.popularCount > 0
    return copy(
        slideCount = e.slideCount,
        popularCount = e.popularCount,
        slide = e.slide.coerceIn(0, maxOf(0, e.slideCount - 1)),
        thumb = e.thumb.coerceIn(0, maxOf(0, e.popularCount - 1)),
        thumbFocusedAtMs = e.nowMs.takeIf { inRow },
        panelOpen = panelOpen && inRow,
        dismissedThumb = null,
        lastAdvanceMs = e.nowMs,
    )
}

private fun HomeState.focus(e: HomeEvent.Focus): HomeState = when {
    e.zone != Zone.ROW -> copy(zone = e.zone, panelOpen = false, thumbFocusedAtMs = null)
    // A repeated focus report for the same thumbnail must not restart the dwell.
    zone == Zone.ROW && e.thumb == thumb && (thumbFocusedAtMs != null || dismissedThumb == thumb) -> this
    else -> copy(
        zone = Zone.ROW,
        thumb = e.thumb,
        thumbFocusedAtMs = e.nowMs.takeIf { popularCount > 0 },
        dismissedThumb = null,
        // An open panel follows the focus straight away.
        panelOpen = panelOpen && zone == Zone.ROW,
    )
}
