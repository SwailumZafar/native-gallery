package com.example.nativegallery.ui

import kotlin.math.abs
import kotlin.math.sign

/** Hysteresis uses consumed pixels, so crossing variable-height rows cannot reverse direction. */
internal class NavigationScrollVisibility(private val hideDistance: Float, private val showDistance: Float) {
    var visible = true
        private set
    private var travel = 0f

    fun reset() { visible = true; travel = 0f }

    fun consume(delta: Float): Boolean? {
        if (!delta.isFinite() || abs(delta) < 0.5f) return null
        if (travel.sign != delta.sign) travel = 0f
        travel += delta
        val next = when {
            visible && travel >= hideDistance -> false
            !visible && travel <= -showDistance -> true
            else -> return null
        }
        visible = next
        travel = 0f
        return next
    }
}
