package dev.buddeck.protocol

// Pure Kotlin: no android.* imports anywhere in this package.

/** CRC-16: init 0xFFFF, reflected poly 0xA001 (CRC-16/MODBUS). Sent low byte first. */
object Crc16 {
    fun compute(data: ByteArray, from: Int = 0, until: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in from until until) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }
}

/**
 * One protocol frame, little-endian:
 * `55 | control(2) | command(2) | length(2) | seq(1) | payload | crc(2) if control & 0x20`.
 */
class Frame(
    val command: Int,
    val sequence: Int,
    val payload: ByteArray = ByteArray(0),
    val control: Int = CONTROL_WITH_CRC,
) {
    val hasCrc: Boolean get() = control and CRC_FLAG != 0

    /** Replies carry the request's command with the top bit cleared: C007 -> 4007. */
    val isEvent: Boolean get() = command and 0xFF00 == 0xE000

    fun encode(): ByteArray {
        val bodySize = HEADER_SIZE + payload.size
        val out = ByteArray(bodySize + if (hasCrc) 2 else 0)
        out[0] = START
        out[1] = (control and 0xFF).toByte()
        out[2] = (control ushr 8 and 0xFF).toByte()
        out[3] = (command and 0xFF).toByte()
        out[4] = (command ushr 8 and 0xFF).toByte()
        out[5] = (payload.size and 0xFF).toByte()
        out[6] = (payload.size ushr 8 and 0xFF).toByte()
        out[7] = sequence.toByte()
        payload.copyInto(out, HEADER_SIZE)
        if (hasCrc) {
            val crc = Crc16.compute(out, 0, bodySize)
            out[bodySize] = (crc and 0xFF).toByte()
            out[bodySize + 1] = (crc ushr 8).toByte()
        }
        return out
    }

    override fun toString(): String =
        "Frame(cmd=%04X seq=%d payload=%s)".format(command, sequence, payload.hex())

    companion object {
        const val START: Byte = 0x55
        const val HEADER_SIZE = 8
        const val CRC_FLAG = 0x20
        /** Bytes `60 01` on the wire. */
        const val CONTROL_WITH_CRC = 0x0160

        fun replyCommandFor(request: Int): Int = request and 0x7FFF
    }
}

fun ByteArray.hex(): String = joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }

fun hexBytes(hex: String): ByteArray {
    val clean = hex.filterNot { it.isWhitespace() }
    require(clean.length % 2 == 0) { "Odd hex length" }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/**
 * Turns a byte stream into frames. Frames can be split across reads or several can
 * arrive in one read, so bytes are buffered until a whole frame is present.
 * A frame with a bad CRC is dropped by skipping its start byte and resyncing.
 */
class FrameParser(
    private val onDiscard: (reason: String, bytes: ByteArray) -> Unit = { _, _ -> },
) {
    private var buffer = ByteArray(0)

    val pendingBytes: Int get() = buffer.size

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<Frame> {
        buffer += bytes.copyOf(length)
        val frames = mutableListOf<Frame>()
        while (true) {
            val start = buffer.indexOf(Frame.START)
            if (start < 0) {
                if (buffer.isNotEmpty()) onDiscard("no start byte", buffer)
                buffer = ByteArray(0)
                break
            }
            if (start > 0) {
                onDiscard("junk before start byte", buffer.copyOfRange(0, start))
                buffer = buffer.copyOfRange(start, buffer.size)
            }
            if (buffer.size < Frame.HEADER_SIZE) break

            val control = u16(1)
            val command = u16(3)
            val length = u16(5)
            val hasCrc = control and Frame.CRC_FLAG != 0
            val total = Frame.HEADER_SIZE + length + if (hasCrc) 2 else 0
            if (length > MAX_PAYLOAD) {
                onDiscard("length $length too large", buffer.copyOfRange(0, Frame.HEADER_SIZE))
                buffer = buffer.copyOfRange(1, buffer.size)
                continue
            }
            if (buffer.size < total) break

            if (hasCrc) {
                val bodySize = Frame.HEADER_SIZE + length
                val expected = u16(bodySize)
                // Our requests (and the brief's vectors) cover the whole frame, but CMF Buds 2a
                // replies cover the payload only (seen on real buds: an empty payload ends `ff ff`).
                val wholeFrame = Crc16.compute(buffer, 0, bodySize)
                val payloadOnly = Crc16.compute(buffer, Frame.HEADER_SIZE, bodySize)
                if (expected != wholeFrame && expected != payloadOnly) {
                    onDiscard("bad CRC", buffer.copyOfRange(0, total))
                    buffer = buffer.copyOfRange(1, buffer.size)
                    continue
                }
            }
            val payload = buffer.copyOfRange(Frame.HEADER_SIZE, Frame.HEADER_SIZE + length)
            frames += Frame(command, buffer[7].toInt() and 0xFF, payload, control)
            buffer = buffer.copyOfRange(total, buffer.size)
        }
        return frames
    }

    fun reset() {
        buffer = ByteArray(0)
    }

    private fun u16(at: Int): Int = (buffer[at].toInt() and 0xFF) or ((buffer[at + 1].toInt() and 0xFF) shl 8)

    companion object {
        const val MAX_PAYLOAD = 1024
    }
}
