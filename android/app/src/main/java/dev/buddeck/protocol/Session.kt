package dev.buddeck.protocol

import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.DebugLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** A byte pipe to the buds: RFCOMM socket on a phone, [FakeBudsDevice] in tests. */
interface Transport {
    /** Opens the connection. Throws BudDeckException. */
    suspend fun open()

    suspend fun write(bytes: ByteArray)

    /** Reads into [buffer]; returns the byte count, or -1 when the connection closed. */
    suspend fun read(buffer: ByteArray): Int

    fun close()
}

/**
 * One request at a time: send, wait for the reply with the same sequence number or time
 * out, then send the next. Everything that is not the awaited reply goes to [onUnsolicited].
 */
class Session(
    private val transport: Transport,
    private val scope: CoroutineScope,
    private val log: DebugLog?,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val onUnsolicited: (Frame) -> Unit = {},
    private val onClosed: (Throwable?) -> Unit = {},
) {
    private val mutex = Mutex()
    private var sequence = 0
    @Volatile
    private var pending: Pending? = null
    private var readerJob: Job? = null
    private val parser = FrameParser { reason, bytes -> log?.error("Discarded ${bytes.size} bytes: $reason [${bytes.hex()}]") }

    @Volatile
    var isOpen: Boolean = false
        private set

    private class Pending(val sequence: Int, val command: Int, val reply: CompletableDeferred<Frame>)

    fun start() {
        isOpen = true
        readerJob = scope.launch {
            val buffer = ByteArray(1024)
            var cause: Throwable? = null
            try {
                while (isActive) {
                    val n = transport.read(buffer)
                    if (n < 0) break
                    if (n == 0) continue
                    parser.feed(buffer, n).forEach(::dispatch)
                }
            } catch (t: Throwable) {
                cause = t
            }
            shutdown(cause)
        }
    }

    private fun dispatch(frame: Frame) {
        log?.rx(frame.encode(), frame.command, Commands.name(frame.command))
        val p = pending
        if (p != null && frame.sequence == p.sequence && !frame.isEvent) {
            if (frame.command != Frame.replyCommandFor(p.command)) {
                log?.info("Reply %04X for request %04X (seq %d)".format(frame.command, p.command, p.sequence))
            }
            p.reply.complete(frame)
        } else {
            onUnsolicited(frame)
        }
    }

    /**
     * Sends [command] and returns the reply. Throws TIMEOUT, NOT_CONNECTED or IO_ERROR.
     * Refuses commands that are not in [Commands.ALLOWED].
     */
    suspend fun request(command: Int, payload: ByteArray = ByteArray(0), timeout: Long = timeoutMs): Frame =
        mutex.withLock {
            if (command !in Commands.ALLOWED) {
                throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "Command %04X is not allowed".format(command))
            }
            if (!isOpen) throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Not connected to the buds")
            sequence = if (sequence >= MAX_SEQUENCE) 1 else sequence + 1
            val frame = Frame(command, sequence, payload)
            val p = Pending(sequence, command, CompletableDeferred())
            pending = p
            try {
                val bytes = frame.encode()
                log?.tx(bytes, command, Commands.name(command))
                try {
                    transport.write(bytes)
                } catch (e: BudDeckException) {
                    throw e
                } catch (e: Exception) {
                    throw BudDeckException(BudDeckErrorCode.IO_ERROR, "Write failed: ${e.message}", e)
                }
                withTimeoutOrNull(timeout) { p.reply.await() }
                    ?: throw BudDeckException(
                        if (isOpen) BudDeckErrorCode.TIMEOUT else BudDeckErrorCode.NOT_CONNECTED,
                        "No reply to %s (%04X) in %d ms".format(Commands.name(command), command, timeout),
                    )
            } finally {
                pending = null
            }
        }

    fun close() = shutdown(null)

    private fun shutdown(cause: Throwable?) {
        if (!isOpen) return
        isOpen = false
        runCatching { transport.close() }
        pending?.reply?.completeExceptionally(
            BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Connection closed", cause),
        )
        readerJob?.cancel()
        parser.reset()
        onClosed(cause)
    }

    companion object {
        /**
         * The reference uses 100 ms. On real CMF Buds 2a most replies take 40-90 ms, but a noise
         * write once took 680 ms, so 600 ms gave false TIMEOUTs.
         */
        const val DEFAULT_TIMEOUT_MS = 1500L
        const val MAX_SEQUENCE = 250
    }
}
