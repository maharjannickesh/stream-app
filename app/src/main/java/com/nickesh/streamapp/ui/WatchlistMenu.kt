package com.nickesh.streamapp.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.data.WatchlistState

val LocalWatchlist = staticCompositionLocalOf<WatchlistState> { error("no WatchlistState") }

/** The menu a card's long press opens; its host is at the root, over every screen. */
val LocalCardMenu = staticCompositionLocalOf<CardMenuController> { error("no CardMenuController") }

/** The menu of a movie or series card. */
fun watchlistMenuItems(summary: TitleSummary, watchlist: WatchlistState): List<CardMenuItem> {
    val label = if (watchlist.isSaved(summary)) "Remove from Watchlist" else "Add to Watchlist"
    return listOf(CardMenuItem(label) { watchlist.toggle(summary) })
}
