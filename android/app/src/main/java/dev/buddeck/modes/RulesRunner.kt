package dev.buddeck.modes

import dev.buddeck.core.BudState
import dev.buddeck.core.DebugLog
import dev.buddeck.core.Rule
import dev.buddeck.core.RuleContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.CONFLATED
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

/**
 * Feeds the phone's context to the rules, so "when X, apply mode Y" happens on its own.
 * Checks every [periodMs] and at once when the buds connect or their battery changes.
 * The controller decides what to apply (first match, skip if already active, paused after a
 * manual change); this only gathers context. Pure Kotlin: the Android lookups come in via
 * [context]. Owner: modes and rules.
 */
class RulesRunner(
    private val scope: CoroutineScope,
    private val state: StateFlow<BudState>,
    /** Read each pass: the list belongs to whichever backend (real/fake) is current. */
    private val rules: () -> List<Rule>,
    private val context: suspend (BudState) -> RuleContext,
    private val apply: suspend (RuleContext) -> Rule?,
    private val log: DebugLog,
    private val periodMs: Long = DEFAULT_PERIOD_MS,
) {
    private var job: Job? = null
    private val wake = Channel<Unit>(CONFLATED)

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            launch {
                state.map { it.isConnected to it.battery }.distinctUntilChanged().collect { wake.trySend(Unit) }
            }
            while (true) {
                checkOnce()
                @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
                select {
                    wake.onReceive {}
                    onTimeout(periodMs) {}
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** One pass. Errors are logged, never thrown: a bad rule must not stop the others. */
    suspend fun checkOnce() {
        val now = state.value
        if (!now.isConnected || rules().none { it.enabled }) return
        try {
            apply(context(now))?.let { log.info("Rule '${it.name}' applied its mode") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("Rules check failed: ${e.message}")
            delay(ERROR_BACKOFF_MS)
        }
    }

    companion object {
        const val DEFAULT_PERIOD_MS = 10_000L
        const val ERROR_BACKOFF_MS = 30_000L
    }
}
