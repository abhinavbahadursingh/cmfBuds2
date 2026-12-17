package dev.buddeck.fake

import dev.buddeck.core.BudDeckErrorCode
import dev.buddeck.core.BudDeckException
import dev.buddeck.core.CustomEq
import dev.buddeck.core.CustomEqInput
import dev.buddeck.core.CustomEqStore
import dev.buddeck.core.DefaultModes
import dev.buddeck.core.Mode
import dev.buddeck.core.ModeInput
import dev.buddeck.core.ModeStore
import dev.buddeck.core.Rule
import dev.buddeck.core.RuleContext
import dev.buddeck.core.RuleInput
import dev.buddeck.core.RuleMatcher
import dev.buddeck.core.RulesEngine
import dev.buddeck.core.notFound
import dev.buddeck.core.toMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/** Working in-memory implementations of the stores and rules engine. Lost on process death. */

private fun newId(prefix: String) = prefix + "-" + UUID.randomUUID().toString().take(8)

class InMemoryCustomEqStore(initial: List<CustomEq> = emptyList()) : CustomEqStore {
    private val _eqs = MutableStateFlow(initial)
    override val eqs: StateFlow<List<CustomEq>> = _eqs.asStateFlow()

    override suspend fun list() = _eqs.value
    override suspend fun get(id: String) = _eqs.value.firstOrNull { it.id == id } ?: notFound("custom EQ", id)

    override suspend fun create(input: CustomEqInput): CustomEq {
        val eq = CustomEq(newId("eq"), input.name, input.bands)
        _eqs.update { it + eq }
        return eq
    }

    override suspend fun update(id: String, input: CustomEqInput): CustomEq {
        val updated = get(id).copy(name = input.name, bands = input.bands)
        _eqs.update { list -> list.map { if (it.id == id) updated else it } }
        return updated
    }

    override suspend fun delete(id: String) {
        get(id)
        _eqs.update { list -> list.filterNot { it.id == id } }
    }
}

class InMemoryModeStore(
    initial: List<Mode> = DefaultModes.exampleModes(),
    /** Restored active mode; ignored if no such mode. */
    initialActive: String? = null,
) : ModeStore {
    private val _modes = MutableStateFlow(initial)
    override val modes: StateFlow<List<Mode>> = _modes.asStateFlow()
    private val _active = MutableStateFlow(initialActive?.takeIf { id -> initial.any { it.id == id } })
    override val activeModeId: StateFlow<String?> = _active.asStateFlow()

    override suspend fun list() = _modes.value
    override suspend fun get(id: String) = _modes.value.firstOrNull { it.id == id } ?: notFound("mode", id)

    override suspend fun create(input: ModeInput): Mode {
        val mode = input.toMode(newId("mode"), builtIn = false)
        _modes.update { it + mode }
        return mode
    }

    override suspend fun update(id: String, input: ModeInput): Mode {
        val old = get(id)
        val updated = input.toMode(id, builtIn = old.builtIn)
        _modes.update { list -> list.map { if (it.id == id) updated else it } }
        return updated
    }

    override suspend fun delete(id: String) {
        get(id)
        _modes.update { list -> list.filterNot { it.id == id } }
        if (_active.value == id) _active.value = null
    }

    override suspend fun setActive(id: String?) {
        if (id != null) get(id)
        _active.value = id
    }
}

class InMemoryRulesEngine(
    initial: List<Rule> = emptyList(),
    /** Restored user pause switch. */
    initialUserPaused: Boolean = false,
) : RulesEngine {
    private val _rules = MutableStateFlow(initial)
    override val rules: StateFlow<List<Rule>> = _rules.asStateFlow()
    private val _userPaused = MutableStateFlow(initialUserPaused)
    private val _manualPaused = MutableStateFlow(false)
    private val _paused = MutableStateFlow(initialUserPaused)
    override val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private fun syncPaused() {
        _paused.value = _userPaused.value || _manualPaused.value
    }

    override suspend fun list() = _rules.value

    private fun get(id: String) = _rules.value.firstOrNull { it.id == id } ?: notFound("rule", id)

    override suspend fun create(input: RuleInput): Rule {
        val rule = Rule(newId("rule"), input.name, input.enabled, input.trigger, input.modeId)
        _rules.update { it + rule }
        return rule
    }

    override suspend fun update(id: String, input: RuleInput): Rule {
        get(id)
        val updated = Rule(id, input.name, input.enabled, input.trigger, input.modeId)
        _rules.update { list -> list.map { if (it.id == id) updated else it } }
        return updated
    }

    override suspend fun delete(id: String) {
        get(id)
        _rules.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun reorder(ids: List<String>): List<Rule> {
        val current = _rules.value
        if (ids.size != current.size || ids.toSet() != current.map { it.id }.toSet()) {
            throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, "reorder needs every rule id exactly once")
        }
        val byId = current.associateBy { it.id }
        _rules.value = ids.map { byId.getValue(it) }
        return _rules.value
    }

    /** User-set pause. Turning it off also clears the manual-change pause. */
    override suspend fun setPaused(paused: Boolean): Boolean {
        _userPaused.value = paused
        if (!paused) _manualPaused.value = false
        syncPaused()
        return _paused.value
    }

    override fun firstMatch(context: RuleContext): Rule? =
        if (_paused.value) null else RuleMatcher.firstMatch(_rules.value, context)

    override suspend fun onManualChange() {
        if (_rules.value.isEmpty()) return
        _manualPaused.value = true
        syncPaused()
    }

    override suspend fun onReconnect() {
        _manualPaused.value = false
        syncPaused()
    }
}
