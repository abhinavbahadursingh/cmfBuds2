package dev.buddeck.buds

/**
 * Delay before the next automatic reconnect. Starts at 2.5 s (time for the buds to finish their
 * own Bluetooth connection) and doubles after each failed attempt up to one minute, so a
 * persistent failure (Nothing X holding the socket, buds out of range) doesn't retry forever
 * every 2.5 s. The buds coming back (ACL connected) or a success resets it. Pure.
 */
class ReconnectBackoff(
    private val firstMs: Long = 2_500L,
    private val maxMs: Long = 60_000L,
) {
    var failures: Int = 0
        private set

    fun nextDelayMs(): Long {
        val shift = failures.coerceAtMost(10)
        return (firstMs shl shift).coerceAtMost(maxMs)
    }

    fun onFailure() {
        failures++
    }

    fun reset() {
        failures = 0
    }
}
