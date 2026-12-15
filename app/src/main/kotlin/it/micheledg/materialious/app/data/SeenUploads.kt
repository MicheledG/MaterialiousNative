package it.micheledg.materialious.app.data

/**
 * Which channels have uploads the viewer has not looked at, for the dot on the Subscriptions strip. A channel is new when
 * its newest loaded upload is later than the time the viewer last opened it, or, for a channel never opened, later than
 * [baseline] (the first time the app looked: older uploads never count as new). Times are epoch seconds.
 */
data class SeenUploads(val baseline: Long = Long.MAX_VALUE, val seen: Map<String, Long> = emptyMap()) {
    fun isNew(channelId: String, latestUpload: Long): Boolean = latestUpload > 0 && latestUpload > (seen[channelId] ?: baseline)

    companion object {
        /** How many channels' marks are kept. */
        const val MAX = 1_000

        val None = SeenUploads()
    }
}
