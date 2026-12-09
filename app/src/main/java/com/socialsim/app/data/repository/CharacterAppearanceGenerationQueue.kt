package com.socialsim.app.data.repository

import android.content.Context
import com.socialsim.app.ai.runtime.LlamaModelSwapper
import com.socialsim.app.ai.runtime.LocalDreamBridge
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.model.CharacterPresence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections

/**
 * Serial background queue for missing AI character profile images.
 * It never runs on the UI thread and yields whenever Roleplay, a DM,
 * Major Character generation, or another native generation is active.
 */
object CharacterAppearanceGenerationQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generationMutex = Mutex()
    private val queuedIds = Collections.synchronizedSet(mutableSetOf<String>())

    fun enqueue(
        context: Context,
        database: AppDatabase,
        characterId: String
    ) {
        if (characterId.isBlank() || !queuedIds.add(characterId)) return

        scope.launch {
            try {
                generationMutex.withLock {
                    val character = database.characterDao().getById(characterId)
                        ?: return@withLock
                    if (!character.isActive || character.isPaused) return@withLock

                    val presenceStore = CharacterPresenceStore(context.applicationContext)
                    if (presenceStore.refreshPresence(characterId) == CharacterPresence.OFFLINE) {
                        return@withLock
                    }

                    val appearance = ProfileAppearanceRepository(
                        context.applicationContext,
                        database
                    )
                    val needsAvatar = appearance.getCharacterProfileImagePath(characterId).isNullOrBlank()
                    val needsBanner = appearance.getCharacterBanner(characterId) == null
                    if (!needsAvatar && !needsBanner) return@withLock

                    if (!hasGenerationCapacity()) return@withLock

                    val bridge = LocalDreamBridge()
                    if (!bridge.checkHealth()) return@withLock

                    val visualDescription = appearance.getCharacterAppearanceDescription(characterId)
                        .ifBlank {
                            listOf(
                                character.displayName,
                                character.personality,
                                character.background,
                                character.additionalTraits
                            ).filter { it.isNotBlank() }.joinToString(". ")
                        }.take(900)

                    if (needsAvatar && hasGenerationCapacity()) {
                        val avatar = bridge.generateImage(
                            prompt = "Photorealistic profile portrait photograph of ${character.displayName}. " +
                                "Visual appearance: $visualDescription. Natural skin texture, realistic facial detail, " +
                                "soft natural lighting, candid professional portrait photography, head and shoulders, " +
                                "centered face, square composition, high detail, no text, no watermark.",
                            negativePrompt = "illustration, anime, cartoon, painting, 3d render, plastic skin, " +
                                "distorted face, extra fingers, text, logo, watermark, blurry, low quality",
                            steps = 30,
                            cfg = 7.0f,
                            size = 512
                        ).getOrNull()
                        if (avatar != null) {
                            appearance.saveGeneratedCharacterAvatar(characterId, avatar)
                            avatar.recycle()
                        }
                    }

                    if (needsBanner && hasGenerationCapacity()) {
                        val banner = bridge.generateImage(
                            prompt = "Photorealistic cinematic wide profile banner photograph for ${character.displayName}. " +
                                "Visual identity and aesthetic: $visualDescription. A believable environment and atmosphere " +
                                "that fits this character, realistic photography, natural light, rich environmental detail, " +
                                "wide landscape composition, no people duplicated, no text, no watermark.",
                            negativePrompt = "illustration, anime, cartoon, painting, 3d render, text, logo, watermark, " +
                                "blurry, low quality, distorted architecture",
                            steps = 30,
                            cfg = 7.0f,
                            size = 768
                        ).getOrNull()
                        if (banner != null) {
                            appearance.saveGeneratedCharacterBanner(characterId, banner)
                            banner.recycle()
                        }
                    }
                }
            } catch (_: Exception) {
                // A missing Local Dream backend or failed image must not affect chat/autonomy.
            } finally {
                queuedIds.remove(characterId)
            }
        }
    }

    private fun hasGenerationCapacity(): Boolean {
        return !LlamaModelSwapper.isRoleplaySessionActive() &&
            !LlamaModelSwapper.hasPendingHighPriorityRequests() &&
            !LlamaModelSwapper.isNativeGenerationBusy()
    }
}
