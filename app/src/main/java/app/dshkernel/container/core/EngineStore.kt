package app.dshkernel.container.core

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.dshkernel.container.model.Engine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "dshkc")

/**
 * 引擎列表持久化。用简单的行格式存储，避免引入序列化库。
 * 行格式：id\u0001name\u0001baseUrl\u0001token
 */
class EngineStore(private val context: Context) {

    private val keyEngines = stringPreferencesKey("engines")

    val engines: Flow<List<Engine>> = context.dataStore.data.map { prefs ->
        decode(prefs[keyEngines] ?: "")
    }

    suspend fun save(list: List<Engine>) {
        context.dataStore.edit { prefs ->
            prefs[keyEngines] = encode(list)
        }
    }

    suspend fun add(engine: Engine) {
        context.dataStore.edit { prefs ->
            val current = decode(prefs[keyEngines] ?: "")
            prefs[keyEngines] = encode(current + engine)
        }
    }

    suspend fun update(engine: Engine) {
        context.dataStore.edit { prefs ->
            val current = decode(prefs[keyEngines] ?: "").toMutableList()
            val idx = current.indexOfFirst { it.id == engine.id }
            if (idx >= 0) current[idx] = engine else current.add(engine)
            prefs[keyEngines] = encode(current)
        }
    }

    suspend fun remove(id: String) {
        context.dataStore.edit { prefs ->
            val current = decode(prefs[keyEngines] ?: "").filterNot { it.id == id }
            prefs[keyEngines] = encode(current)
        }
    }

    private fun encode(list: List<Engine>): String =
        list.joinToString("\n") { "${it.id}\u0001${it.name}\u0001${it.baseUrl}\u0001${it.token}" }

    private fun decode(raw: String): List<Engine> =
        raw.split("\n").mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val parts = line.split("\u0001")
            if (parts.size < 3) return@mapNotNull null
            Engine(
                id = parts[0],
                name = parts[1],
                baseUrl = parts[2].trimEnd('/'),
                token = parts.getOrElse(3) { "" }
            )
        }
}
