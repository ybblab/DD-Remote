// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

/**
 * Picks how many frames per second and how many bits per second the stream may use.
 *
 * It steps down promptly when a viewer cannot keep up (the send queue overflowed) and waits
 * longer before stepping back up after repeated congestion, so a cellular or relayed link settles
 * at a steady rate instead of oscillating at the ceiling. The viewer can also cap the rate.
 * Android virtual displays are composed at 60 Hz, which is the ceiling.
 */
internal class QualityController(private val now: () -> Long) {
    data class Level(val fps: Int, val bitrateScale: Double)

    private var level = 0
    private var cap = 60
    private var lastChange = Long.MIN_VALUE / 2
    private var lastCongestion = Long.MIN_VALUE / 2
    private var upQuietMs = STEP_UP_QUIET_MS

    @Synchronized fun current(): Level = LEVELS[maxOf(level, floorLevel())]

    /** The viewer's cap in frames per second; 60 means automatic. Returns true when the level changed. */
    @Synchronized fun setCap(fps: Int): Boolean {
        val before = current()
        cap = fps.coerceIn(1, 60)
        level = maxOf(level, floorLevel())
        return current() != before
    }

    /** A viewer's queue overflowed. Returns true when the level changed. */
    @Synchronized fun onCongestion(): Boolean {
        val t = now()
        val hadRecentCongestion = lastCongestion >= 0 && t - lastCongestion < STEP_UP_MAX_QUIET_MS
        lastCongestion = t
        if (t - lastChange < STEP_DOWN_GAP_MS || level >= LEVELS.lastIndex) return false
        if (hadRecentCongestion) upQuietMs = minOf(STEP_UP_MAX_QUIET_MS, upQuietMs * 2)
        level++
        lastChange = t
        return true
    }

    /** Call regularly. Returns true when a quiet stretch lets the level step back up. */
    @Synchronized fun tick(): Boolean {
        val t = now()
        if (level <= floorLevel() || t - lastCongestion < upQuietMs || t - lastChange < upQuietMs) return false
        level--
        lastChange = t
        upQuietMs = maxOf(STEP_UP_QUIET_MS, upQuietMs / 2)
        return true
    }

    @Synchronized fun reset() {
        level = 0
        cap = 60
        lastChange = Long.MIN_VALUE / 2
        lastCongestion = Long.MIN_VALUE / 2
        upQuietMs = STEP_UP_QUIET_MS
    }

    private fun floorLevel() = LEVELS.indexOfFirst { it.fps <= cap }.coerceAtLeast(0)

    companion object {
        val LEVELS = listOf(Level(60, 1.0), Level(45, 0.75), Level(30, 0.55), Level(15, 0.35), Level(10, 0.25), Level(5, 0.18))
        const val STEP_DOWN_GAP_MS = 1_500L
        const val STEP_UP_QUIET_MS = 20_000L
        const val STEP_UP_MAX_QUIET_MS = 60_000L
    }
}
