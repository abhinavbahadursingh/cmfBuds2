package dev.buddeck.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Ring buffer of every frame sent and received, plus info/error lines. Shared by all backends. */
class DebugLog(
    private val capacity: Int = 2000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val buffer = ArrayDeque<DebugFrame>()
    private val _frames = MutableSharedFlow<DebugFrame>(extraBufferCapacity = 256)
    val frames: SharedFlow<DebugFrame> = _frames.asSharedFlow()

    fun snapshot(): List<DebugFrame> = synchronized(buffer) { buffer.toList() }

    fun clear() = synchronized(buffer) { buffer.clear() }

    fun tx(bytes: ByteArray, command: Int?, note: String = "") =
        add(FrameDirection.TX, bytes.toHex(), command, note)

    fun rx(bytes: ByteArray, command: Int?, note: String = "") =
        add(FrameDirection.RX, bytes.toHex(), command, note)

    fun info(note: String) = add(FrameDirection.INFO, "", null, note)

    fun error(note: String) = add(FrameDirection.ERROR, "", null, note)

    private fun add(direction: FrameDirection, hex: String, command: Int?, note: String) {
        val frame = DebugFrame(
            timestamp = clock(),
            direction = direction,
            hex = hex,
            command = command?.let { "%04X".format(it) } ?: "",
            note = note,
        )
        synchronized(buffer) {
            buffer.addLast(frame)
            while (buffer.size > capacity) buffer.removeFirst()
        }
        _frames.tryEmit(frame)
    }
}

fun ByteArray.toHex(): String = joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }
