package dev.buddeck.system

import dev.buddeck.core.BudDeckController
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.NoiseMode
import kotlin.coroutines.cancellation.CancellationException

// Pure Kotlin (no android.* imports). Owner: system controls.

/** Everything a tile, widget button or notification button can ask for. */
sealed interface ControlCommand {
    data class SetNoise(val mode: NoiseMode) : ControlCommand
    data object CycleNoise : ControlCommand
    data object ToggleLowLag : ControlCommand
    data class ApplyMode(val id: String) : ControlCommand
    data object Connect : ControlCommand

    /** Encodes a command as an intent action + one string extra (null when unused). */
    fun toAction(): Pair<String, String?> = when (this) {
        is SetNoise -> ACTION_SET_NOISE to mode.wire
        CycleNoise -> ACTION_CYCLE_NOISE to null
        ToggleLowLag -> ACTION_TOGGLE_LOW_LAG to null
        is ApplyMode -> ACTION_APPLY_MODE to id
        Connect -> ACTION_CONNECT to null
    }

    /** Distinct per command so PendingIntents do not overwrite each other. */
    val requestCode: Int
        get() = when (this) {
            is SetNoise -> 100 + mode.ordinal
            CycleNoise -> 200
            ToggleLowLag -> 201
            Connect -> 202
            is ApplyMode -> 300 + (id.hashCode() and 0xFFFF)
        }

    companion object {
        private const val PREFIX = "dev.buddeck.action."
        const val ACTION_SET_NOISE = PREFIX + "SET_NOISE"
        const val ACTION_CYCLE_NOISE = PREFIX + "CYCLE_NOISE"
        const val ACTION_TOGGLE_LOW_LAG = PREFIX + "TOGGLE_LOW_LAG"
        const val ACTION_APPLY_MODE = PREFIX + "APPLY_MODE"
        const val ACTION_CONNECT = PREFIX + "CONNECT"

        /** Inverse of [toAction]; null for anything that is not one of ours or is malformed. */
        fun fromAction(action: String?, arg: String?): ControlCommand? = when (action) {
            ACTION_SET_NOISE -> NoiseMode.entries.firstOrNull { it.wire == arg }?.let { SetNoise(it) }
            ACTION_CYCLE_NOISE -> CycleNoise
            ACTION_TOGGLE_LOW_LAG -> ToggleLowLag
            ACTION_APPLY_MODE -> arg?.takeIf { it.isNotBlank() }?.let { ApplyMode(it) }
            ACTION_CONNECT -> Connect
            else -> null
        }
    }
}

sealed interface ControlResult {
    data class Done(val message: String) : ControlResult
    data class Failed(val code: BudDeckErrorCode, val message: String) : ControlResult
}

/**
 * Runs a [ControlCommand] through the controller, the same path the app's screens use, so
 * manual changes clear the active mode and pause rules. Never throws (except cancellation):
 * the result says what happened in words short enough for a toast.
 *
 * [connect] is BudDeckGraph.connect in the app (starts the service as well).
 */
class ControlActions(
    private val controller: BudDeckController,
    private val connect: suspend () -> Unit,
) {
    suspend fun run(command: ControlCommand): ControlResult = try {
        execute(command)
    } catch (e: CancellationException) {
        throw e
    } catch (e: BudDeckException) {
        ControlResult.Failed(e.code, failureMessage(e.code, e.message))
    } catch (e: Exception) {
        ControlResult.Failed(BudDeckErrorCode.UNKNOWN, failureMessage(BudDeckErrorCode.UNKNOWN, e.message))
    }

    private suspend fun execute(command: ControlCommand): ControlResult {
        if (command == ControlCommand.Connect) {
            connect()
            val state = controller.snapshot()
            return if (state.isConnected) {
                ControlResult.Done("Connected")
            } else {
                ControlResult.Failed(BudDeckErrorCode.NOT_CONNECTED, ControlsPresenter.connectionLabel(state))
            }
        }
        // Read the current state before writing anything (brief: read before write).
        val state = controller.snapshot()
        if (!state.isConnected) {
            throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Buds not connected")
        }
        return when (command) {
            is ControlCommand.SetNoise -> {
                val readBack = controller.setNoiseMode(command.mode)
                ControlResult.Done(ControlsPresenter.noiseLabel(readBack))
            }
            ControlCommand.CycleNoise -> {
                val readBack = controller.cycleNoiseMode()
                ControlResult.Done(ControlsPresenter.noiseLabel(readBack))
            }
            ControlCommand.ToggleLowLag -> {
                val current = state.lowLag
                    ?: throw BudDeckException(BudDeckErrorCode.UNSUPPORTED, "Low lag not read yet")
                val readBack = controller.setLowLag(!current)
                ControlResult.Done(if (readBack) "Low lag on" else "Low lag off")
            }
            is ControlCommand.ApplyMode -> {
                val name = controller.listModes().firstOrNull { it.id == command.id }?.name
                    ?: throw BudDeckException(BudDeckErrorCode.NOT_FOUND, "That mode no longer exists")
                controller.applyMode(command.id)
                ControlResult.Done(name)
            }
            ControlCommand.Connect -> error("handled above")
        }
    }

    companion object {
        fun failureMessage(code: BudDeckErrorCode, detail: String?): String = when (code) {
            BudDeckErrorCode.NOT_CONNECTED -> "Buds not connected"
            BudDeckErrorCode.SOCKET_BUSY -> "Buds busy: close Nothing X"
            BudDeckErrorCode.BLUETOOTH_OFF -> "Bluetooth is off"
            BudDeckErrorCode.PERMISSION_DENIED -> "Open BudDeck to grant Bluetooth permission"
            BudDeckErrorCode.DEVICE_NOT_BONDED -> "Buds not paired"
            BudDeckErrorCode.TIMEOUT -> "Buds did not answer"
            BudDeckErrorCode.WRITE_REJECTED -> "Buds refused the change"
            BudDeckErrorCode.NOT_IMPLEMENTED -> "Not available yet"
            else -> detail?.takeIf { it.isNotBlank() } ?: "Something went wrong"
        }
    }
}
