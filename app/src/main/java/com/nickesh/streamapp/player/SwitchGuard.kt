package com.nickesh.streamapp.player

import com.nickesh.streamapp.data.DONE

/**
 * Keeps a switch of source from finishing a title. The new copy may be shorter than the place
 * carried into it, which would read as watched to the end and drop it from Continue watching. So
 * nothing is saved after a switch until the new copy has been seen short of its end.
 */
internal class SwitchGuard {
    // The place taken into the last switch, until the new copy is seen short of its end.
    private var carried: Long? = null

    /** Whether this place in the stream must not be saved. An unknown length is negative. */
    fun holdsBack(positionMs: Long, durationMs: Long): Boolean {
        if (carried == null) return false
        if (durationMs <= 0 || positionMs.toFloat() / durationMs >= DONE) return true
        carried = null
        return false
    }

    /**
     * Where the next copy should start, for a switch made at [positionMs]. A copy that ended early
     * hands on the place it was given, not its own end.
     */
    fun switching(positionMs: Long, durationMs: Long): Long {
        val overran = holdsBack(positionMs, durationMs) && durationMs > 0
        val from = carried.takeIf { overran } ?: positionMs
        carried = from
        return from
    }
}
