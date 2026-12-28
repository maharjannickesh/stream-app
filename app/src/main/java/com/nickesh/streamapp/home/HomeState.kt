package com.nickesh.streamapp.home

enum class Zone { MENU, SLIDESHOW, ROW }

data class HomeState(
    val slideCount: Int,
    val popularCount: Int,
    val zone: Zone,
    val slide: Int = 0,
    val thumb: Int = 0,
    /** When the current dwell started; null outside the row, or until the next tick after ClosePanel. */
    val thumbFocusedAtMs: Long? = null,
    val panelOpen: Boolean = false,
    val lastAdvanceMs: Long = 0,
)

sealed interface HomeEvent {
    data class Tick(val nowMs: Long) : HomeEvent
    data class Focus(val zone: Zone, val thumb: Int = 0, val nowMs: Long) : HomeEvent
    data class SlideStep(val delta: Int, val nowMs: Long) : HomeEvent
    object ClosePanel : HomeEvent
    /** Ticking starts again after a gap, so time spent away must not count. */
    data class Resume(val nowMs: Long) : HomeEvent
}

const val DWELL_MS = 3000L
const val ADVANCE_MS = 8000L

fun initialHomeState(slideCount: Int, popularCount: Int, nowMs: Long): HomeState {
    val zone = if (slideCount > 0) Zone.SLIDESHOW else Zone.ROW
    return HomeState(
        slideCount = slideCount,
        popularCount = popularCount,
        zone = zone,
        thumbFocusedAtMs = nowMs.takeIf { zone == Zone.ROW && popularCount > 0 },
        lastAdvanceMs = nowMs,
    )
}

fun reduce(s: HomeState, e: HomeEvent): HomeState = when (e) {
    is HomeEvent.Tick -> s.dwell(e.nowMs).advance(e.nowMs)
    is HomeEvent.Focus -> s.focus(e)
    is HomeEvent.SlideStep ->
        if (s.slideCount == 0) s
        else s.copy(slide = (s.slide + e.delta).mod(s.slideCount), lastAdvanceMs = e.nowMs)
    HomeEvent.ClosePanel ->
        s.copy(zone = Zone.ROW, panelOpen = false, thumbFocusedAtMs = null)
    is HomeEvent.Resume ->
        s.copy(lastAdvanceMs = e.nowMs, thumbFocusedAtMs = s.thumbFocusedAtMs?.let { e.nowMs })
}

val HomeState.dwellProgress: (nowMs: Long) -> Float
    get() = { nowMs ->
        val since = thumbFocusedAtMs
        if (zone != Zone.ROW || panelOpen || since == null) 0f
        else ((nowMs - since).toFloat() / DWELL_MS).coerceIn(0f, 1f)
    }

private fun HomeState.dwell(nowMs: Long): HomeState {
    if (zone != Zone.ROW || panelOpen || popularCount == 0) return this
    // ClosePanel carries no time, so the restarted dwell begins at the first tick after it.
    val since = thumbFocusedAtMs ?: return copy(thumbFocusedAtMs = nowMs)
    return if (nowMs - since >= DWELL_MS) copy(panelOpen = true) else this
}

private fun HomeState.advance(nowMs: Long): HomeState = when {
    // Paused: keep the timer current so closing the panel gives the slide a full interval.
    panelOpen -> copy(lastAdvanceMs = nowMs)
    slideCount > 0 && nowMs - lastAdvanceMs >= ADVANCE_MS ->
        copy(slide = (slide + 1).mod(slideCount), lastAdvanceMs = nowMs)
    else -> this
}

private fun HomeState.focus(e: HomeEvent.Focus): HomeState = when {
    e.zone != Zone.ROW -> copy(zone = e.zone, panelOpen = false, thumbFocusedAtMs = null)
    // A repeated focus report for the same thumbnail must not restart the dwell.
    zone == Zone.ROW && e.thumb == thumb && thumbFocusedAtMs != null -> this
    else -> copy(
        zone = Zone.ROW,
        thumb = e.thumb,
        thumbFocusedAtMs = e.nowMs.takeIf { popularCount > 0 },
        // An open panel follows the focus straight away.
        panelOpen = panelOpen && zone == Zone.ROW,
    )
}
