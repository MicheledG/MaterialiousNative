package it.micheledg.materialious.player

/**
 * Keeps a load that ends while the app is away (no picture in picture, no background play) from starting the video unseen.
 * [requestPlay] says whether to start now; false means it was remembered and [release] answers true once the viewer is back.
 */
internal class BackgroundHold {
    var held = false
        private set
    private var pending = false

    fun hold(loading: Boolean) {
        held = true
        if (loading) pending = true
    }

    /** True when a start was waiting for the viewer to come back. */
    fun release(): Boolean {
        held = false
        return pending.also { pending = false }
    }

    fun requestPlay(): Boolean {
        if (held) pending = true
        return !held
    }

    /** A new video replaces whatever was waiting. */
    fun reset() { pending = false }
}
