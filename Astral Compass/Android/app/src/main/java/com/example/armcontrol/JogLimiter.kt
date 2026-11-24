package com.example.armcontrol

import com.example.armcontrol.models.Position
import kotlin.math.abs
import kotlin.math.sign

/**
 * Anti-windup for the pan/tilt pad.
 *
 * Jogging sends *delta* commands, and the firmware adds each one to its target. If the motors can't
 * keep up with the commanded rate, the target runs further and further ahead of the actual position,
 * and after the finger lifts the turret keeps travelling to a target that is no longer wanted.
 *
 * Instead of fixing that up on release, this keeps the lead small the whole time: each delta is
 * scaled down as the lead (target - actual) in the direction of travel approaches [maxLeadDeg], so
 * the target tracks the turret at the turret's own speed. On release the turret has at most a
 * couple of degrees left to travel, and no absolute "correction" command is needed.
 *
 * The lead is measured from telemetry, which arrives [latencyMs] late, so deltas sent within that
 * window are added on top (they are in the firmware's target but not yet in the telemetry).
 *
 * @param panSign  +1 if a positive pan delta increases telemetry azimuth, -1 if it decreases it.
 * @param tiltSign +1 if a positive tilt delta increases telemetry elevation, -1 if it decreases it.
 */
class JogLimiter(
    private val maxLeadDeg: Float = 3f,
    private val latencyMs: Long = 100,
    private val panSign: Float = 1f,
    private val tiltSign: Float = 1f
) {
    private val sentPan = ArrayDeque<Pair<Long, Float>>()
    private val sentTilt = ArrayDeque<Pair<Long, Float>>()

    /** Returns the (pan, tilt) deltas that are safe to send now. */
    fun limit(wantPan: Float, wantTilt: Float, target: Position, actual: Position, nowMs: Long): Pair<Float, Float> {
        val pan = limitAxis(wantPan, wrap180(target.azimuth - actual.azimuth), panSign, sentPan, nowMs)
        val tilt = limitAxis(wantTilt, target.elevation - actual.elevation, tiltSign, sentTilt, nowMs)
        return pan to tilt
    }

    /** Call when the finger lifts or the connection resets. */
    fun reset() {
        sentPan.clear()
        sentTilt.clear()
    }

    private fun limitAxis(
        want: Float,
        telemetryLead: Float,
        axisSign: Float,
        sent: ArrayDeque<Pair<Long, Float>>,
        now: Long
    ): Float {
        while (sent.isNotEmpty() && now - sent.first().first > latencyMs) sent.removeFirst()
        if (want == 0f) return 0f

        // Everything below is in "command direction" (positive = same way as a positive delta).
        val inFlight = sent.sumOf { it.second.toDouble() }.toFloat()
        val lead = telemetryLead * axisSign + inFlight

        // Lead already in the direction we want to push eats into the budget; lead the other way adds room.
        val headroom = maxLeadDeg - lead * sign(want)
        val scale = (headroom / maxLeadDeg).coerceIn(0f, 1f)
        val out = want * scale
        if (abs(out) >= MIN_DELTA) sent.addLast(now to out)
        return out
    }

    private fun wrap180(d: Float): Float {
        var x = d % 360f
        if (x > 180f) x -= 360f
        if (x < -180f) x += 360f
        return x
    }

    private companion object {
        const val MIN_DELTA = 0.05f
    }
}
