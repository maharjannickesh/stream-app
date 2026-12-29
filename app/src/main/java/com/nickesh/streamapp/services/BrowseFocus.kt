package com.nickesh.streamapp.services

import com.nickesh.streamapp.data.CategoryHome

/** Where focus is, when it is not on a row of the list. */
internal const val ON_NAV = -1

/** The slideshow's row key; rails go by their genre ids, which are positive. */
internal const val HERO_ROW = -2

/** The rows of the page in screen order, by a key that stays with a row as others arrive. */
internal fun browseRowKeys(home: CategoryHome): List<Int> =
    (if (home.hero.isEmpty()) emptyList() else listOf(HERO_ROW)) + home.rails.map { it.id }

/** Where the row [key] is now; the first row if it is gone. */
internal fun rowIndex(key: Int, keys: List<Int>): Int = keys.indexOf(key).coerceAtLeast(0)

/** What the rows owe focus after their content changed under the user. */
internal enum class SwapFocus { KEEP, REFOCUS, SCROLL }

/**
 * [hadFocus] and [hasFocus] are whether the rows held focus before and after the change. Focus that
 * was elsewhere is left there; focus lost with a removed poster goes back; a focused row that
 * [rowMoved] is scrolled to.
 */
internal fun swapFocus(hadFocus: Boolean, hasFocus: Boolean, rowMoved: Boolean): SwapFocus = when {
    !hadFocus -> SwapFocus.KEEP
    !hasFocus -> SwapFocus.REFOCUS
    rowMoved -> SwapFocus.SCROLL
    else -> SwapFocus.KEEP
}
