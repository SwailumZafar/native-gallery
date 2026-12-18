package com.example.nativegallery.ui.components

/** Drawing-pass bookkeeping, not snapshot state: stopping a clock must not reset its pose. */
internal class RefreshArtworkMotion {
    var rotation = 0f; private set
    var cycle = 0f; private set
    private var previous = RefreshPhase.Idle
    private var startRotation = 0f
    private var startCycle = 0f

    fun update(phase: RefreshPhase, pull: Float, clock: Float) {
        if (phase == RefreshPhase.Refreshing) {
            if (previous != RefreshPhase.Refreshing) {
                startRotation = rotation
                startCycle = cycle
            }
            rotation = startRotation + clock * 360f
            cycle = (startCycle + clock) % 1f
        } else if (phase == RefreshPhase.Idle) {
            rotation = pull.coerceIn(0f, 1.35f) * 230f
            cycle = pull.coerceIn(0f, 1.35f) * .18f
        }
        // Success keeps the last displayed pose while the checkmark fades in.
        previous = phase
    }
}
