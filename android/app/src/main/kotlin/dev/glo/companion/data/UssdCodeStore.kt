package dev.glo.companion.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One saved USSD shortcut, e.g. "Balance" → `*310#`. */
data class UssdCode(val label: String, val code: String)

/**
 * Saved USSD codes, ported from zlt/ussd_store.py: labels are unique ignoring
 * case, saving an existing label replaces its code, and anything unreadable
 * reads back as an empty list rather than an error.
 *
 * The list logic is in [UssdCodes] so it is testable without a DataStore.
 */
object UssdCodes {
    fun decode(raw: String?): List<UssdCode> {
        if (raw.isNullOrEmpty()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
            ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val label = (obj["label"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val code = (obj["code"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            UssdCode(label, code)
        }
    }

    fun encode(codes: List<UssdCode>): String = JsonArray(
        codes.map { JsonObject(mapOf("label" to JsonPrimitive(it.label), "code" to JsonPrimitive(it.code))) },
    ).toString()

    fun save(codes: List<UssdCode>, label: String, code: String): List<UssdCode> {
        val clean = UssdCode(label.trim(), code.trim())
        val index = codes.indexOfFirst { it.label.equals(clean.label, ignoreCase = true) }
        return if (index >= 0) {
            codes.toMutableList().also { it[index] = clean }
        } else {
            codes + clean
        }
    }

    fun remove(codes: List<UssdCode>, label: String): List<UssdCode> =
        codes.filterNot { it.label.equals(label.trim(), ignoreCase = true) }
}

private val Context.ussdDataStore: DataStore<Preferences> by preferencesDataStore(name = "ussd_codes")

class UssdCodeStore(context: Context) {
    private val store = context.applicationContext.ussdDataStore

    val codes: Flow<List<UssdCode>> = store.data.map { UssdCodes.decode(it[KEY]) }

    suspend fun save(label: String, code: String) {
        store.edit { it[KEY] = UssdCodes.encode(UssdCodes.save(UssdCodes.decode(it[KEY]), label, code)) }
    }

    suspend fun remove(label: String) {
        store.edit { it[KEY] = UssdCodes.encode(UssdCodes.remove(UssdCodes.decode(it[KEY]), label)) }
    }

    private companion object {
        val KEY = stringPreferencesKey("codes")
    }
}
