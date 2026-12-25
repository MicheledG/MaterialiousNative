package it.micheledg.materialious.player.ui

/** What the activity is asked to do with the screen orientation. */
enum class OrientationRequest { FREE, LANDSCAPE, PORTRAIT, VERTICAL_VIDEO }

/**
 * When the video is full screen and which orientation the activity is asked for, free of any view.
 *
 * - Landscape (the phone is held that way) is full screen.
 * - The full screen button forces landscape until the phone is turned upright again, which leaves
 *   full screen; the button and back leave it at once.
 * - A vertical video goes full screen where it is, upright, without turning the phone
 *   ([OrientationRequest.VERTICAL_VIDEO]); turning the phone still gives the landscape view.
 * - Leaving full screen from a phone held in landscape forces portrait until the phone is upright,
 *   otherwise the sensor would put it straight back.
 *
 * [sensorDegrees] is `OrientationEventListener`'s angle: 0 upright, 90 and 270 on a side,
 * [UNKNOWN] when the device is flat or has no reading.
 */
class FullscreenPolicy {
    var request: OrientationRequest = OrientationRequest.FREE
        private set
    private var sawLandscapeSensor = false
    private var lastSensor = UNKNOWN

    fun isFullscreen(configLandscape: Boolean): Boolean =
        request == OrientationRequest.LANDSCAPE || request == OrientationRequest.VERTICAL_VIDEO || (configLandscape && request != OrientationRequest.PORTRAIT)

    /** The full screen button, or a swipe; [verticalVideo] keeps a portrait phone upright. */
    fun toggle(configLandscape: Boolean, verticalVideo: Boolean = false) {
        if (isFullscreen(configLandscape)) leave(configLandscape) else enter(verticalVideo && !configLandscape)
    }

    /** Swipe up or pinch out: enters full screen, and does nothing when already there. */
    fun enterFullscreen(configLandscape: Boolean, verticalVideo: Boolean = false) {
        if (!isFullscreen(configLandscape)) enter(verticalVideo && !configLandscape)
    }

    /** Swipe down or pinch in: leaves full screen, and does nothing when not there. */
    fun exitFullscreen(configLandscape: Boolean) {
        if (isFullscreen(configLandscape)) leave(configLandscape)
    }

    /** Back: true when it left full screen and so is consumed. */
    fun back(configLandscape: Boolean): Boolean {
        if (!isFullscreen(configLandscape)) return false
        leave(configLandscape)
        return true
    }

    /** The player shrank to its bar without the viewer leaving full screen first (a link opened a page): the app is free to turn. */
    fun onMinimised() {
        if (request != OrientationRequest.LANDSCAPE && request != OrientationRequest.VERTICAL_VIDEO) return
        sawLandscapeSensor = false
        request = OrientationRequest.FREE
    }

    private fun enter(vertical: Boolean) {
        if (vertical) {
            request = OrientationRequest.VERTICAL_VIDEO
            return
        }
        request = OrientationRequest.LANDSCAPE
        sawLandscapeSensor = isLandscape(lastSensor)
    }

    private fun leave(configLandscape: Boolean) {
        sawLandscapeSensor = false
        request = if (configLandscape && !isUpright(lastSensor)) OrientationRequest.PORTRAIT else OrientationRequest.FREE
    }

    fun onSensor(degrees: Int) {
        lastSensor = degrees
        when (request) {
            OrientationRequest.LANDSCAPE -> {
                if (isLandscape(degrees)) sawLandscapeSensor = true
                else if (isUpright(degrees) && sawLandscapeSensor) request = OrientationRequest.FREE
            }
            OrientationRequest.PORTRAIT -> if (isUpright(degrees)) request = OrientationRequest.FREE
            // Turning the phone on its side hands over to the landscape view, which the sensor then keeps.
            OrientationRequest.VERTICAL_VIDEO -> if (isLandscape(degrees)) request = OrientationRequest.FREE
            OrientationRequest.FREE -> Unit
        }
    }

    /** The window became portrait: a forced portrait is released unless the sensor says the phone is on its side. */
    fun onPortraitConfig() {
        if (request == OrientationRequest.PORTRAIT && !isLandscape(lastSensor)) request = OrientationRequest.FREE
    }

    companion object {
        const val UNKNOWN = -1
        fun isLandscape(d: Int) = d in 60..120 || d in 240..300
        fun isUpright(d: Int) = d in 0..30 || d >= 330 || d in 150..210
    }
}
