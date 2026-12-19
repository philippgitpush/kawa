package com.philippgitpush.kawa.ui

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.SoundEffectConstants

/**
 * Plays the platform UI tick for focus moves and confirmations. This respects the system
 * "touch sounds" / sound effects setting and uses no bundled audio assets.
 */
object UiSounds {
    private const val FOCUS_DEBOUNCE_MS = 35L
    private const val USER_INPUT_WINDOW_MS = 140L

    private val lock = Any()
    private var audioManager: AudioManager? = null
    private var lastUserKeyAt = 0L
    private var lastFocusAt = 0L
    private var playedForDirectionKey = true

    fun init(context: Context) {
        if (audioManager != null) return
        synchronized(lock) {
            if (audioManager != null) return
            audioManager = (context.applicationContext ?: context)
                .getSystemService(AudioManager::class.java)
        }
    }

    /** Marks a real D-pad input so only user-driven focus changes play the tick. */
    fun noteDirectionKey() {
        synchronized(lock) {
            lastUserKeyAt = SystemClock.uptimeMillis()
            playedForDirectionKey = false
        }
    }

    fun focus() {
        val now = SystemClock.uptimeMillis()
        val shouldPlay = synchronized(lock) {
            when {
                now - lastUserKeyAt > USER_INPUT_WINDOW_MS -> false
                playedForDirectionKey -> false
                now - lastFocusAt < FOCUS_DEBOUNCE_MS -> false
                else -> {
                    playedForDirectionKey = true
                    lastFocusAt = now
                    true
                }
            }
        }
        if (shouldPlay) play(SoundEffectConstants.CLICK)
    }

    fun confirm() {
        synchronized(lock) {
            // A confirmation opens menus/screens that move focus; that focus change belongs
            // to the confirmation, not a second tick.
            lastUserKeyAt = 0L
            lastFocusAt = SystemClock.uptimeMillis()
            playedForDirectionKey = true
        }
        play(SoundEffectConstants.CLICK)
    }

    private fun play(effect: Int) {
        val manager = audioManager ?: return
        runCatching { manager.playSoundEffect(effect) }
    }
}
