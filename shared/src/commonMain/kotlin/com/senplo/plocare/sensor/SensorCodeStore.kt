package com.senplo.plocare.sensor

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

/** One text that the platform keeps encrypted on this phone only. Every call can block and can throw. */
interface SecretStorage {
    fun read(): String?

    fun write(value: String)

    fun delete()
}

/**
 * Keeps the label codes (PoP) of sensors that accepted them, so that a sensor on the wall needs no second scan. An entry
 * belongs to one purifier on the server, and with it to one account. Sensors are named as on their label.
 *
 * A code that cannot be read counts as not stored; the user then scans the label.
 */
class SensorCodeStore(
    private val storage: SecretStorage,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** [knownSensors] are the sensors that this phone had seen at the purifier when it saved the code. */
    @Serializable
    private class Entry(val sensor: String, val code: String, val purifierId: String, val knownSensors: Set<String>) {
        // The code is a device secret; keep it out of logs.
        override fun toString(): String = "Entry(sensor=$sensor)"
    }

    private val mutex = Mutex()

    /** Counts the deletions by the user, so that a save that waited for one does not bring the code back. Counted when done. */
    @Volatile
    private var deletions = 0

    suspend fun hasCodeFor(purifierId: String): Boolean = locked { load().any { it.purifierId == purifierId } }

    /**
     * The label of the sensor that measures this purifier now. [listed] is the current list of the server, the most
     * recently seen sensor first. A replaced sensor stays on it, so a sensor that was not there when the code was saved
     * means that another phone replaced this one.
     */
    suspend fun find(purifierId: String, listed: List<String>): SensorLabel? = locked {
        load().find { it.purifierId == purifierId && it.sensor == listed.firstOrNull() && it.knownSensors.containsAll(listed) }
            ?.let { SensorLabel(it.sensor, it.code) }
    }

    /**
     * Call only after the sensor accepted the code of [label]. [replaces] deletes the codes of the earlier sensors of
     * this purifier.
     */
    suspend fun save(label: SensorLabel, purifierId: String, listed: List<String>, replaces: Boolean = false) {
        val before = deletions
        locked { if (deletions == before) put(label, purifierId, listed, replaces) }
    }

    private fun put(label: SensorLabel, purifierId: String, listed: List<String>, replaces: Boolean) {
        val entries = load()
        val (same, other) = entries.partition { it.purifierId == purifierId }
        val known = same.flatMap { it.knownSensors } + listed + label.name
        store(
            (if (replaces) other else entries).filterNot { it.sensor == label.name } +
                Entry(label.name, label.pop, purifierId, known.toSet()),
        )
    }

    /** The sensor refused [label]. Returns false when this code was not the stored one. */
    suspend fun deleteRefused(label: SensorLabel): Boolean = locked { delete { it.sensor == label.name && it.code == label.pop } }

    suspend fun deletePurifier(purifierId: String) {
        locked {
            delete { it.purifierId == purifierId }
            deletions++
        }
    }

    suspend fun clear(): Unit = locked {
        drop()
        deletions++
    }

    private fun delete(matches: (Entry) -> Boolean): Boolean {
        val entries = load()
        val left = entries.filterNot(matches)
        if (left.size == entries.size) return false
        store(left)
        return true
    }

    private fun load(): List<Entry> = try {
        storage.read()?.let { Json.decodeFromString(ListSerializer(Entry.serializer()), it) }.orEmpty()
    } catch (_: Exception) {
        drop()
        emptyList()
    }

    private fun store(entries: List<Entry>) {
        if (entries.isEmpty()) return drop()
        try {
            storage.write(Json.encodeToString(ListSerializer(Entry.serializer()), entries))
        } catch (_: Exception) {
            drop()
        }
    }

    private fun drop() {
        runCatching { storage.delete() }
    }

    /** A change that started is finished also when the user leaves the screen. */
    private suspend fun <T> locked(block: () -> T): T =
        withContext(NonCancellable + dispatcher) { mutex.withLock { block() } }
}
