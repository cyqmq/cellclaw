package com.cellclaw.skills

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SkillGateStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("cellclaw_skill_gate", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }

    fun save(gate: PendingSkillGate) {
        runCatching { prefs.edit().putString(KEY_CURRENT, json.encodeToString(gate)).apply() }
    }

    fun current(): PendingSkillGate? {
        val raw = prefs.getString(KEY_CURRENT, null) ?: return null
        return runCatching { json.decodeFromString<PendingSkillGate>(raw) }.getOrNull()
    }

    fun load(token: String?): PendingSkillGate? {
        val gate = current() ?: return null
        if (token != null && gate.token != token) return null
        return gate
    }

    fun clear() {
        prefs.edit().remove(KEY_CURRENT).apply()
    }

    companion object {
        private const val KEY_CURRENT = "pending_gate"
    }
}
