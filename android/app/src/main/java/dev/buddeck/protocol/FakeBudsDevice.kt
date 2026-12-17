package dev.buddeck.protocol

import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.GestureSlot
import kotlinx.coroutines.channels.Channel

/**
 * Simulated buds at the byte level: decodes request frames and answers like the real
 * device as described in the brief. Used by protocol and repository unit tests.
 * (The emulator UI uses dev.buddeck.fake.FakeBudsRepository instead.)
 */
class FakeBudsDevice(
    /** Reply to C01C with the model id. Set false to test the fall-back-to-name path. */
    var answersModel: Boolean = true,
    /** Commands that get no reply at all, to test timeouts. */
    val silent: MutableSet<Int> = mutableSetOf(),
    /** Split every reply into chunks of this size (0 = whole frames). */
    var chunkSize: Int = 0,
    /** Write commands that are acknowledged but not applied, to test WRITE_REJECTED. */
    val ignoredWrites: MutableSet<Int> = mutableSetOf(),
) : Transport {

    var batteryPayload: ByteArray = hexBytes("03 02 50 03 d2 04 3c") // L 80, R 82 charging, case 60
    var noiseCode: Int = 0x05
    var eqPresetCode: Int = 0x07
    var bassPayload: ByteArray = hexBytes("00 02")
    var lowLagPayload: ByteArray = hexBytes("02 00")
    /** Real 2a C044 reply: 44 bytes, preamp -6, all three gains +6, freq and Q zero. */
    var customEqPayload: ByteArray = hexBytes(
        "03 0000c0c0 00 0000c040 00000000 00000000 01 0000c040 00000000 00000000 02 0000c040 00000000 00000000",
    )
    /** Find-my-buds writes received: (ear code, ring). */
    val rings = mutableListOf<Pair<Int, Boolean>>()
    var dualConnection: Int = 0x00
    /** (status, MAC, name); real 2a layout, two per page. */
    val paired = mutableListOf(
        Triple(0x11, "B8:7E:39:38:7D:D2", "Phone"),
        Triple(0x01, "C8:80:6D:41:02:AF", "Laptop"),
        Triple(0x00, "AC:C0:48:A4:1E:DC", "Tablet"),
    )
    var gestureTable: ByteArray = Payloads.encodeGestureTable(DefaultModes.FACTORY_GESTURES)
    var firmware: String = "1.0.1.42"

    val received = mutableListOf<Frame>()
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val parser = FrameParser()
    private var open = false
    private var eventSequence = 0

    override suspend fun open() {
        open = true
    }

    override suspend fun write(bytes: ByteArray) {
        if (!open) throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Fake device closed")
        parser.feed(bytes).forEach { request ->
            received += request
            if (request.command !in silent) replyTo(request)?.let(::deliver)
        }
    }

    override suspend fun read(buffer: ByteArray): Int {
        val chunk = incoming.receiveCatching().getOrNull() ?: return -1
        chunk.copyInto(buffer)
        return chunk.size
    }

    override fun close() {
        open = false
        incoming.close()
    }

    /** Push an unsolicited event, e.g. a battery change. */
    fun sendEvent(command: Int, payload: ByteArray) {
        eventSequence = (eventSequence % 250) + 1
        deliver(Frame(command, eventSequence, payload).encode())
    }

    /** Push raw bytes (for split/joined/bad-CRC tests). */
    fun sendRaw(bytes: ByteArray) {
        incoming.trySend(bytes)
    }

    private fun deliver(bytes: ByteArray) {
        if (chunkSize <= 0) {
            incoming.trySend(bytes)
        } else {
            bytes.toList().chunked(chunkSize).forEach { incoming.trySend(it.toByteArray()) }
        }
    }

    private fun replyTo(req: Frame): ByteArray? {
        if (req.command in ignoredWrites) return Frame(Frame.replyCommandFor(req.command), req.sequence).encode()
        val p = req.payload
        val payload: ByteArray = when (req.command) {
            Commands.GET_PROTOCOL -> hexBytes("01")
            Commands.ACTIVATE -> ByteArray(0)
            Commands.GET_MODEL -> if (answersModel) hexBytes("85 b1 00 00") else return null
            Commands.GET_BATTERY -> batteryPayload
            Commands.GET_NOISE -> byteArrayOf(0x01, noiseCode.toByte(), 0x00)
            Commands.SET_NOISE -> {
                noiseCode = p[1].toInt() and 0xFF
                ByteArray(0)
            }
            Commands.GET_EQ_PRESET -> byteArrayOf(eqPresetCode.toByte(), 0x00)
            Commands.SET_EQ_PRESET -> {
                eqPresetCode = p[0].toInt() and 0xFF
                ByteArray(0)
            }
            Commands.GET_BASS -> bassPayload
            Commands.SET_BASS -> {
                bassPayload = p.copyOf()
                ByteArray(0)
            }
            Commands.GET_LOW_LAG -> lowLagPayload
            Commands.SET_LOW_LAG -> {
                lowLagPayload = p.copyOf()
                ByteArray(0)
            }
            Commands.GET_GESTURES -> gestureTable
            Commands.SET_GESTURE -> {
                applyGestureWrite(p)
                ByteArray(0)
            }
            Commands.GET_CUSTOM_EQ -> customEqPayload
            Commands.SET_CUSTOM_EQ -> {
                customEqPayload = p.copyOf()
                ByteArray(0)
            }
            Commands.FIND_BUDS -> {
                rings += (p[0].toInt() and 0xFF) to (p[1].toInt() == 1)
                ByteArray(0)
            }
            Commands.GET_DUAL_CONNECTION -> byteArrayOf(dualConnection.toByte())
            Commands.SET_DUAL_CONNECTION -> {
                dualConnection = p[0].toInt() and 0xFF
                ByteArray(0)
            }
            Commands.GET_PAIRED_DEVICES -> pairedPage(p[0].toInt() and 0xFF)
            Commands.SET_PAIRED_DEVICE -> {
                val mac = p.copyOfRange(1, 7).joinToString(":") { "%02X".format(it) }
                val i = paired.indexOfFirst { it.second == mac }
                if (i >= 0) paired[i] = paired[i].copy(first = if (p[0].toInt() == 1) 0x11 else 0x01)
                ByteArray(0)
            }
            Commands.GET_FIRMWARE -> firmware.toByteArray(Charsets.US_ASCII)
            else -> ByteArray(0)
        }
        return Frame(Frame.replyCommandFor(req.command), req.sequence, payload).encode()
    }

    private fun pairedPage(offset: Int): ByteArray {
        val page = paired.drop(offset).take(2)
        val out = mutableListOf(paired.size, offset, page.size)
        page.forEach { (status, mac, name) ->
            out += status
            out += mac.split(":").map { it.toInt(16) }
            val bytes = name.toByteArray(Charsets.UTF_8)
            out += bytes.size
            out += bytes.map { it.toInt() and 0xFF }
        }
        return ByteArray(out.size) { out[it].toByte() }
    }

    private fun applyGestureWrite(p: ByteArray) {
        // [01, ear, 01, gesture, action]
        val slots: MutableList<GestureSlot> = Payloads.decodeGestures(gestureTable).toMutableList()
        val written = Payloads.decodeGestures(byteArrayOf(1, p[1], p[2], p[3], p[4])).firstOrNull() ?: return
        val i = slots.indexOfFirst { it.ear == written.ear && it.gesture == written.gesture }
        if (i >= 0) slots[i] = written else slots += written
        gestureTable = Payloads.encodeGestureTable(slots)
    }
}
