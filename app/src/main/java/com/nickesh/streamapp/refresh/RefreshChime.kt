package com.nickesh.streamapp.refresh

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.nickesh.streamapp.R

private const val VOLUME = 0.6f

/** The short sounds for how a refresh ended. Loads on creation; [release] when done with it. */
class RefreshChime(context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            // Media, so it follows the TV's volume. SoundPool takes no audio focus.
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val done = pool.load(context, R.raw.refresh_done, 1)
    private val failed = pool.load(context, R.raw.refresh_failed, 1)

    fun play(outcome: ManualOutcome) {
        val sound = when (outcome) {
            ManualOutcome.Started -> return
            ManualOutcome.Done -> done
            ManualOutcome.Failed -> failed
        }
        pool.play(sound, VOLUME, VOLUME, 1, 0, 1f)
    }

    fun release() = pool.release()
}
