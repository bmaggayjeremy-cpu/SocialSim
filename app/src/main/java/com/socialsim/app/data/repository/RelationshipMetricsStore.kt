package com.socialsim.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.relationshipMetricsDataStore by preferencesDataStore(
    name = "socialsim_relationship_metrics"
)

/**
 * Directed, account-to-account relationship metrics stored outside Room.
 *
 * IDs are opaque strings supplied by the caller. Prefixing IDs at the UI
 * boundary (for example "account:<id>" and "character:<id>") prevents
 * collisions between account and character identifiers.
 */
data class RelationshipMetrics(
    val affinity: Int = 0,
    val trust: Int = 0,
    val respect: Int = 0,
    val bondStrength: Int = 0,
    val intimacy: Int = 0,
    val passion: Int = 0,
    val rivalry: Int = 0,
    val resentment: Int = 0,
    val obsession: Int = 0,
    val obsessionEnabled: Boolean = false,
    val obsessionTargetId: String = "",
    val obsessionTargetHandle: String = "",
    val lonelinessTriggerEnabled: Boolean = false,
    val lonelinessThreshold: Int = 90,
    val lastLonelinessTriggerAt: Long = 0L
) {
    val obsessionUnlocked: Boolean
        get() = affinity > 100 || obsessionEnabled

    fun normalized(): RelationshipMetrics = copy(
        affinity = affinity.coerceIn(-100, 120),
        trust = trust.coerceIn(0, 100),
        respect = respect.coerceIn(-100, 100),
        bondStrength = bondStrength.coerceIn(0, 100),
        intimacy = intimacy.coerceIn(0, 100),
        passion = passion.coerceIn(0, 100),
        rivalry = rivalry.coerceIn(0, 100),
        resentment = resentment.coerceIn(0, 100),
        obsession = obsession.coerceIn(0, 100),
        lonelinessThreshold = lonelinessThreshold.coerceIn(1, 100)
    )
}

class RelationshipMetricsStore(context: Context) {

    private val appContext = context.applicationContext
    private val metricsKey = stringPreferencesKey("directed_metrics_json_v1")

    /**
     * Observe one direction only: A -> B is independent from B -> A.
     */
    fun observe(fromId: String, toId: String): Flow<RelationshipMetrics> {
        requireValidPair(fromId, toId)
        val pairKey = pairKey(fromId, toId)

        return appContext.relationshipMetricsDataStore.data.map { preferences ->
            decode(preferences[metricsKey]).optJSONObject(pairKey)
                ?.toMetrics()
                ?: RelationshipMetrics()
        }
    }

    suspend fun get(fromId: String, toId: String): RelationshipMetrics {
        return observe(fromId, toId).first()
    }

    suspend fun save(
        fromId: String,
        toId: String,
        metrics: RelationshipMetrics
    ) {
        requireValidPair(fromId, toId)
        val pairKey = pairKey(fromId, toId)
        val normalized = metrics.normalized()

        appContext.relationshipMetricsDataStore.edit { preferences ->
            val root = decode(preferences[metricsKey])
            root.put(pairKey, normalized.toJson())
            preferences[metricsKey] = root.toString()
        }
    }

    /**
     * Optional rare trigger. When enabled, a high loneliness score can enable
     * obsession once per seven days for this directed pair.
     *
     * The caller decides how to calculate/pass a loneliness score. No
     * background worker is started by this store.
     */
    suspend fun evaluateLonelinessTrigger(
        fromId: String,
        toId: String,
        lonelinessScore: Int,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        requireValidPair(fromId, toId)
        val pairKey = pairKey(fromId, toId)
        var triggered = false

        appContext.relationshipMetricsDataStore.edit { preferences ->
            val root = decode(preferences[metricsKey])
            val current = root.optJSONObject(pairKey)?.toMetrics()
                ?: RelationshipMetrics()

            val cooldownElapsed =
                current.lastLonelinessTriggerAt == 0L ||
                    now - current.lastLonelinessTriggerAt >= LONELINESS_COOLDOWN_MILLIS

            if (
                current.lonelinessTriggerEnabled &&
                lonelinessScore.coerceIn(0, 100) >= current.lonelinessThreshold &&
                cooldownElapsed &&
                !current.obsessionEnabled
            ) {
                root.put(
                    pairKey,
                    current.copy(
                        obsessionEnabled = true,
                        lastLonelinessTriggerAt = now
                    ).normalized().toJson()
                )
                triggered = true
            }
        }

        return triggered
    }

    suspend fun clear(fromId: String, toId: String) {
        requireValidPair(fromId, toId)
        val pairKey = pairKey(fromId, toId)

        appContext.relationshipMetricsDataStore.edit { preferences ->
            val root = decode(preferences[metricsKey])
            root.remove(pairKey)
            preferences[metricsKey] = root.toString()
        }
    }

    private fun pairKey(fromId: String, toId: String): String =
        "$fromId\u001f$toId"

    private fun requireValidPair(fromId: String, toId: String) {
        require(fromId.isNotBlank()) { "The source account/character ID is required." }
        require(toId.isNotBlank()) { "The target account/character ID is required." }
        require(fromId != toId) { "An account or character cannot relate to itself." }
    }

    private fun decode(raw: String?): JSONObject =
        try {
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }

    private fun JSONObject.toMetrics(): RelationshipMetrics = RelationshipMetrics(
        affinity = optInt("affinity", 0),
        trust = optInt("trust", 0),
        respect = optInt("respect", 0),
        bondStrength = optInt("bondStrength", 0),
        intimacy = optInt("intimacy", 0),
        passion = optInt("passion", 0),
        rivalry = optInt("rivalry", 0),
        resentment = optInt("resentment", 0),
        obsession = optInt("obsession", 0),
        obsessionEnabled = optBoolean("obsessionEnabled", false),
        obsessionTargetId = optString("obsessionTargetId", ""),
        obsessionTargetHandle = optString("obsessionTargetHandle", ""),
        lonelinessTriggerEnabled = optBoolean("lonelinessTriggerEnabled", false),
        lonelinessThreshold = optInt("lonelinessThreshold", 90),
        lastLonelinessTriggerAt = optLong("lastLonelinessTriggerAt", 0L)
    ).normalized()

    private fun RelationshipMetrics.toJson(): JSONObject = JSONObject().apply {
        put("affinity", affinity)
        put("trust", trust)
        put("respect", respect)
        put("bondStrength", bondStrength)
        put("intimacy", intimacy)
        put("passion", passion)
        put("rivalry", rivalry)
        put("resentment", resentment)
        put("obsession", obsession)
        put("obsessionEnabled", obsessionEnabled)
        put("obsessionTargetId", obsessionTargetId)
        put("obsessionTargetHandle", obsessionTargetHandle)
        put("lonelinessTriggerEnabled", lonelinessTriggerEnabled)
        put("lonelinessThreshold", lonelinessThreshold)
        put("lastLonelinessTriggerAt", lastLonelinessTriggerAt)
    }

    private companion object {
        const val LONELINESS_COOLDOWN_MILLIS = 7L * 24L * 60L * 60L * 1000L
    }
}
