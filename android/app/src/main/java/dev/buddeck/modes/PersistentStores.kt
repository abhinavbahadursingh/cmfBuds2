package dev.buddeck.modes

import android.content.Context
import dev.buddeck.core.CustomEq
import dev.buddeck.core.CustomEqInput
import dev.buddeck.core.CustomEqStore
import dev.buddeck.core.Mode
import dev.buddeck.core.ModeInput
import dev.buddeck.core.ModeStore
import dev.buddeck.core.Rule
import dev.buddeck.core.RuleContext
import dev.buddeck.core.RuleInput
import dev.buddeck.core.RulesEngine
import dev.buddeck.core.notImplemented
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// Owner: modes and rules. Replace these with DataStore or Room implementations.
// Until then every suspend method rejects with NOT_IMPLEMENTED, while the flows stay empty
// so that the controller and M1 keep working. Use dev.buddeck.fake.* as the behaviour reference.

/** M2 storage for named custom EQs (built by the modes and rules session with the other stores). */
class PersistentCustomEqStore(@Suppress("unused") private val context: Context) : CustomEqStore {
    override val eqs: StateFlow<List<CustomEq>> = MutableStateFlow(emptyList())
    override suspend fun list(): List<CustomEq> = notImplemented("M2", "Saved custom EQs")
    override suspend fun get(id: String): CustomEq = notImplemented("M2", "Saved custom EQs")
    override suspend fun create(input: CustomEqInput): CustomEq = notImplemented("M2", "Saved custom EQs")
    override suspend fun update(id: String, input: CustomEqInput): CustomEq = notImplemented("M2", "Saved custom EQs")
    override suspend fun delete(id: String): Unit = notImplemented("M2", "Saved custom EQs")
}

class PersistentModeStore(@Suppress("unused") private val context: Context) : ModeStore {
    override val modes: StateFlow<List<Mode>> = MutableStateFlow(emptyList())
    override val activeModeId: StateFlow<String?> = MutableStateFlow(null)
    override suspend fun list(): List<Mode> = notImplemented("M4", "Modes")
    override suspend fun get(id: String): Mode = notImplemented("M4", "Modes")
    override suspend fun create(input: ModeInput): Mode = notImplemented("M4", "Modes")
    override suspend fun update(id: String, input: ModeInput): Mode = notImplemented("M4", "Modes")
    override suspend fun delete(id: String): Unit = notImplemented("M4", "Modes")
    override suspend fun setActive(id: String?): Unit = notImplemented("M4", "Modes")
}

class PersistentRulesEngine(@Suppress("unused") private val context: Context) : RulesEngine {
    override val rules: StateFlow<List<Rule>> = MutableStateFlow(emptyList())
    override val paused: StateFlow<Boolean> = MutableStateFlow(false)
    override suspend fun list(): List<Rule> = notImplemented("M5", "Rules")
    override suspend fun create(input: RuleInput): Rule = notImplemented("M5", "Rules")
    override suspend fun update(id: String, input: RuleInput): Rule = notImplemented("M5", "Rules")
    override suspend fun delete(id: String): Unit = notImplemented("M5", "Rules")
    override suspend fun reorder(ids: List<String>): List<Rule> = notImplemented("M5", "Rules")
    override suspend fun setPaused(paused: Boolean): Boolean = notImplemented("M5", "Rules")
    override fun firstMatch(context: RuleContext): Rule? = null
    override suspend fun onManualChange(): Unit = notImplemented("M5", "Rules")
    override suspend fun onReconnect(): Unit = notImplemented("M5", "Rules")
}
