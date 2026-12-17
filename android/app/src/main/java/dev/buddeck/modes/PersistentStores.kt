package dev.buddeck.modes

import android.content.Context
import android.util.AtomicFile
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
import dev.buddeck.core.RulesEngine
import dev.buddeck.fake.InMemoryCustomEqStore
import dev.buddeck.fake.InMemoryModeStore
import dev.buddeck.fake.InMemoryRulesEngine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

// Owner: modes and rules.
//
// Saved data lives in small JSON files in the app's private storage. The in-memory stores in
// dev.buddeck.fake are the behaviour reference, so these wrap them and write the file after
// every change. Reads come from memory. One Mutex per store keeps "change, then save" atomic.

/** One text file. The Android implementation writes atomically; tests use [MemoryTextFile]. */
interface TextFile {
    fun read(): String?
    fun write(text: String)
    /** Keeps an unreadable file aside instead of overwriting it. */
    fun quarantine()
}

class AndroidTextFile(context: Context, name: String) : TextFile {
    private val dir = File(context.filesDir, "buddeck").apply { mkdirs() }
    private val file = AtomicFile(File(dir, name))

    override fun read(): String? = try {
        file.readFully().toString(Charsets.UTF_8)
    } catch (_: java.io.FileNotFoundException) {
        null
    }

    override fun write(text: String) {
        val out = file.startWrite()
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    override fun quarantine() {
        val base = file.baseFile
        if (base.exists()) base.renameTo(File(base.parentFile, base.name + ".bad-" + System.currentTimeMillis()))
    }
}

class MemoryTextFile(var text: String? = null) : TextFile {
    var quarantined: String? = null
    override fun read() = text
    override fun write(text: String) {
        this.text = text
    }
    override fun quarantine() {
        quarantined = text
        text = null
    }
}

/** Reads [file] with [decode]; on a missing file returns null, on a bad one sets it aside. */
private fun <T> load(file: TextFile, decode: (String) -> T): T? {
    val text = file.read() ?: return null
    return try {
        decode(text)
    } catch (_: Exception) {
        file.quarantine()
        null
    }
}

class PersistentCustomEqStore(private val file: TextFile) : CustomEqStore {
    constructor(context: Context) : this(AndroidTextFile(context, "custom-eqs.json"))

    private val mem = InMemoryCustomEqStore(load(file, StoreCodec::decodeEqs).orEmpty())
    private val lock = Mutex()
    override val eqs: StateFlow<List<CustomEq>> = mem.eqs

    private suspend fun <T> change(block: suspend () -> T): T = lock.withLock {
        block().also { file.write(StoreCodec.encodeEqs(mem.eqs.value)) }
    }

    override suspend fun list() = mem.list()
    override suspend fun get(id: String) = mem.get(id)
    override suspend fun create(input: CustomEqInput) = change { mem.create(input) }
    override suspend fun update(id: String, input: CustomEqInput) = change { mem.update(id, input) }
    override suspend fun delete(id: String) = change { mem.delete(id) }
}

/** Seeded with the four example modes the first time (no file yet). */
class PersistentModeStore(private val file: TextFile) : ModeStore {
    constructor(context: Context) : this(AndroidTextFile(context, "modes.json"))

    private val mem: InMemoryModeStore
    private val lock = Mutex()

    init {
        val saved = load(file, StoreCodec::decodeModes)
        mem = InMemoryModeStore(saved?.modes ?: DefaultModes.exampleModes(), saved?.activeModeId)
        if (saved == null) save()
    }

    override val modes: StateFlow<List<Mode>> = mem.modes
    override val activeModeId: StateFlow<String?> = mem.activeModeId

    private fun save() = file.write(StoreCodec.encodeModes(StoreCodec.ModesFile(mem.modes.value, mem.activeModeId.value)))

    private suspend fun <T> change(block: suspend () -> T): T = lock.withLock { block().also { save() } }

    override suspend fun list() = mem.list()
    override suspend fun get(id: String) = mem.get(id)
    override suspend fun create(input: ModeInput) = change { mem.create(input) }
    override suspend fun update(id: String, input: ModeInput) = change { mem.update(id, input) }
    override suspend fun delete(id: String) = change { mem.delete(id) }
    override suspend fun setActive(id: String?) = change { mem.setActive(id) }
}

/**
 * Rules and the user's pause switch are saved. The pause caused by a manual change is not:
 * it lasts until the next reconnect, and a restart is a reconnect.
 */
class PersistentRulesEngine(private val file: TextFile) : RulesEngine {
    constructor(context: Context) : this(AndroidTextFile(context, "rules.json"))

    private val mem: InMemoryRulesEngine
    private var userPaused: Boolean
    private val lock = Mutex()

    init {
        val saved = load(file, StoreCodec::decodeRules)
        userPaused = saved?.userPaused ?: false
        mem = InMemoryRulesEngine(saved?.rules.orEmpty(), userPaused)
    }

    override val rules: StateFlow<List<Rule>> = mem.rules
    override val paused: StateFlow<Boolean> = mem.paused

    private fun save() = file.write(StoreCodec.encodeRules(StoreCodec.RulesFile(mem.rules.value, userPaused)))

    private suspend fun <T> change(block: suspend () -> T): T = lock.withLock { block().also { save() } }

    override suspend fun list() = mem.list()
    override suspend fun create(input: RuleInput) = change { mem.create(input) }
    override suspend fun update(id: String, input: RuleInput) = change { mem.update(id, input) }
    override suspend fun delete(id: String) = change { mem.delete(id) }
    override suspend fun reorder(ids: List<String>) = change { mem.reorder(ids) }
    override suspend fun setPaused(paused: Boolean) = change {
        userPaused = paused
        mem.setPaused(paused)
    }
    override fun firstMatch(context: RuleContext): Rule? = mem.firstMatch(context)
    override suspend fun onManualChange() = mem.onManualChange()
    override suspend fun onReconnect() = mem.onReconnect()
}
