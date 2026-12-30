package com.nickesh.streamapp.screensaver

const val SCREENSAVER_IDLE_MS = 180_000L

fun shouldStartScreensaver(
    nowMs: Long,
    lastInteractionMs: Long,
    idleMs: Long,
    isPlaying: Boolean,
    hasTrending: Boolean,
    alreadyActive: Boolean,
): Boolean = !isPlaying && hasTrending && !alreadyActive && nowMs - lastInteractionMs >= idleMs

fun nextSlideIndex(current: Int, count: Int): Int = if (count <= 0) 0 else (current + 1) % count
