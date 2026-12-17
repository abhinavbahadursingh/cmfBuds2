package dev.buddeck.system

import dev.buddeck.core.BudDeckController
import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.DebugLog
import dev.buddeck.core.VoiceGestureAction
import dev.buddeck.core.VoiceHandlerStatus
import kotlin.coroutines.cancellation.CancellationException

// M6: the buds' voice-assistant gesture, caught by BudDeck and turned into a phone action.
// Pure Kotlin (no android.* imports). Owner: system controls. Android glue: VoiceGestureAndroid.kt.

/** One delivery of a headset voice intent, with what the phone looked like at the time. */
data class VoiceTrigger(
    /** The intent action, e.g. android.intent.action.VOICE_COMMAND. */
    val intentAction: String?,
    val screenOn: Boolean,
    val locked: Boolean,
    /** Who sent the intent (referrer), when Android says. Helps tell Bluetooth from other sources. */
    val source: String? = null,
)

sealed interface VoiceOutcome {
    /** A second delivery of the same gesture inside the duplicate window. */
    data object Duplicate : VoiceOutcome
    data class Done(val action: VoiceGestureAction, val detail: String) : VoiceOutcome
    data class Failed(val action: VoiceGestureAction, val code: BudDeckErrorCode, val reason: String) : VoiceOutcome
}

/** The phone-side effects. Real ones need Android; tests use fakes. */
interface VoiceGestureEffects {
    /** Sends one play/pause media key press. */
    fun playPause()

    /** Applies the next saved mode; returns its name. Throws [BudDeckException] when it cannot. */
    suspend fun nextMode(): String

    /** Turns the torch on or off; returns the new state. Throws [BudDeckException] when it cannot. */
    suspend fun toggleTorch(): Boolean
}

/**
 * Drops repeats of one gesture. A single press can arrive twice (normal and hands-free intents,
 * or a new intent to an activity that is still finishing). The window runs from the last trigger
 * that was accepted, so a burst of repeats cannot stretch it.
 */
class TriggerDebouncer(
    private val windowMs: Long = 1_000,
    private val clock: () -> Long,
) {
    private var lastAccepted: Long? = null

    @Synchronized
    fun accept(): Boolean {
        val now = clock()
        val last = lastAccepted
        if (last != null && now - last < windowMs) return false
        lastAccepted = now
        return true
    }
}

/**
 * Decides what one trigger does, runs it and writes one debug log line per trigger.
 * Never throws (except cancellation).
 */
class VoiceGestureHandler(
    private val action: () -> VoiceGestureAction,
    private val effects: VoiceGestureEffects,
    private val debouncer: TriggerDebouncer,
    private val log: DebugLog,
) {
    suspend fun handle(trigger: VoiceTrigger): VoiceOutcome {
        if (!debouncer.accept()) {
            log.info(logLine(trigger, null, "ignored duplicate"))
            return VoiceOutcome.Duplicate
        }
        val chosen = action()
        val outcome = try {
            VoiceOutcome.Done(chosen, run(chosen))
        } catch (e: CancellationException) {
            throw e
        } catch (e: BudDeckException) {
            VoiceOutcome.Failed(chosen, e.code, e.message ?: e.code.name)
        } catch (e: Exception) {
            VoiceOutcome.Failed(chosen, BudDeckErrorCode.UNKNOWN, e.message ?: e.toString())
        }
        when (outcome) {
            is VoiceOutcome.Done -> log.info(logLine(trigger, chosen, "ok: ${outcome.detail}"))
            is VoiceOutcome.Failed -> log.error(logLine(trigger, chosen, "failed: ${outcome.code} ${outcome.reason}"))
            VoiceOutcome.Duplicate -> Unit
        }
        return outcome
    }

    private suspend fun run(action: VoiceGestureAction): String = when (action) {
        VoiceGestureAction.PLAY_PAUSE -> {
            effects.playPause()
            "sent play/pause"
        }
        VoiceGestureAction.NEXT_MODE -> "applied mode ${effects.nextMode()}"
        VoiceGestureAction.TOGGLE_TORCH -> if (effects.toggleTorch()) "torch on" else "torch off"
        VoiceGestureAction.NOTHING -> "nothing to do"
    }

    companion object {
        fun logLine(t: VoiceTrigger, action: VoiceGestureAction?, result: String): String =
            "Voice gesture: action=${action?.wire ?: "-"} result=$result " +
                "screen=${if (t.screenOn) "on" else "off"} locked=${if (t.locked) "yes" else "no"} " +
                "intent=${t.intentAction?.substringAfterLast('.') ?: "?"}" +
                (t.source?.let { " from=$it" } ?: "")
    }
}

/**
 * "Next mode": the saved mode after the active one, in list order, wrapping round; the first
 * mode when none is active. Goes through the controller like a mode chip does, so rules pause
 * until the next reconnect.
 *
 * [ensureConnected] is BudDeckGraph's existing connect path when the user wants the buds
 * connected; it throws [BudDeckException] when they cannot be reached.
 */
class NextModeAction(
    private val controller: BudDeckController,
    private val ensureConnected: suspend () -> Unit,
) {
    suspend fun run(): String {
        if (!controller.snapshot().isConnected) ensureConnected()
        if (!controller.snapshot().isConnected) {
            throw BudDeckException(BudDeckErrorCode.NOT_CONNECTED, "Buds not reachable")
        }
        val modes = controller.listModes()
        val id = pick(modes.map { it.id }, controller.snapshot().activeModeId)
            ?: throw BudDeckException(BudDeckErrorCode.NOT_FOUND, "No saved modes")
        controller.applyMode(id)
        return modes.first { it.id == id }.name
    }

    companion object {
        fun pick(ids: List<String>, activeId: String?): String? {
            if (ids.isEmpty()) return null
            val i = ids.indexOf(activeId)
            return if (i < 0) ids.first() else ids[(i + 1) % ids.size]
        }
    }
}

/** The two headset voice intents: normal, and hands-free (sent while the phone is locked). */
enum class VoiceIntentKind { NORMAL, LOCKED }

/**
 * Which intent the "Make BudDeck the default" button should ask about next: one with no
 * default yet, so Android shows its list with an Always option. Null when both are set, or when
 * another app is the default (Android would open that app; its default must be cleared first).
 */
fun intentNeedingDefault(normal: VoiceHandlerStatus, locked: VoiceHandlerStatus): VoiceIntentKind? = when {
    normal == VoiceHandlerStatus.ASK_EACH_TIME -> VoiceIntentKind.NORMAL
    locked == VoiceHandlerStatus.ASK_EACH_TIME -> VoiceIntentKind.LOCKED
    else -> null
}
