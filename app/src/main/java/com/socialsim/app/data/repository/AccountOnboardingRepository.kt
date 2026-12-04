package com.socialsim.app.data.repository

import androidx.room.withTransaction
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.AccountEntity
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.CharacterSnapshotEntity
import com.socialsim.app.data.entity.PostEntity
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.Locale

object SocialHandleRules {
    private val HANDLE_PATTERN = Regex("^[a-z0-9._]{1,15}$")

    fun normalize(raw: String): String {
        return raw.trim()
            .removePrefix("@")
            .lowercase(Locale.ROOT)
    }

    fun validationMessage(raw: String): String? {
        val handle = normalize(raw)

        return when {
            handle.isBlank() ->
                "Please enter a handle."

            handle.length > 15 ->
                "Handles can contain at most 15 characters."

            !HANDLE_PATTERN.matches(handle) ->
                "Use only lowercase letters, numbers, dots, and underscores. No spaces."

            else -> null
        }
    }
}

class AccountOnboardingRepository(
    private val database: AppDatabase
) {
    /**
     * Creates a password-free local Main or Alt identity.
     *
     * Handle uniqueness is checked across BOTH accounts and characters
     * inside a Room transaction. The database's existing unique indexes
     * remain an additional safeguard within each individual table.
     */
    suspend fun createUserAccount(
        displayName: String,
        rawHandle: String,
        bio: String,
        requestedType: String
    ): AccountEntity {
        val cleanName = displayName.trim()
        val cleanBio = bio.trim()
        val handle = SocialHandleRules.normalize(rawHandle)
        val accountType = requestedType.trim().uppercase(Locale.ROOT)

        require(cleanName.isNotBlank()) {
            "Please enter a display name."
        }
        require(cleanName.length <= 40) {
            "Display names can contain at most 40 characters."
        }
        require(cleanBio.length <= 160) {
            "Your bio can contain at most 160 characters."
        }
        SocialHandleRules.validationMessage(rawHandle)?.let {
            throw IllegalArgumentException(it)
        }
        require(accountType == "MAIN" || accountType == "ALT") {
            "Choose either a Main or Alt account."
        }

        return database.withTransaction {
            val accounts = database.accountDao().getAll().firstValue()
            val characters = database.characterDao().getAll().firstValue()

            val alreadyUsed = accounts.any {
                SocialHandleRules.normalize(it.username) == handle
            } || characters.any {
                SocialHandleRules.normalize(it.username) == handle
            }

            require(!alreadyUsed) {
                "@$handle is already taken. Please choose another handle."
            }

            val hasMain = accounts.any {
                it.accountType.equals("MAIN", true) || it.isMain
            }

            if (accountType == "MAIN") {
                require(!hasMain) {
                    "A Main account already exists. Create an Alt account instead."
                }
            } else {
                require(hasMain) {
                    "Please create your Main account before creating an Alt account."
                }
            }

            val account = AccountEntity(
                username = handle,
                displayName = cleanName,
                bio = cleanBio,
                accountType = accountType,
                isMain = accountType == "MAIN",
                isActive = true
            )

            database.accountDao().insert(account)
            account
        }
    }

    /**
     * Seeds a starter world only when the database has neither AI accounts
     * nor NPC characters. Existing user-created characters are preserved.
     *
     * Each starter character is inserted through the existing Room trigger,
     * which creates its AI account and one-to-one link. The generated account
     * is then assigned the NPC's checked, creative handle.
     *
     * This method never enables autonomy and never loads a model.
     */
    suspend fun ensureStarterWorld() {
        database.withTransaction {
            val accountDao = database.accountDao()
            val characterDao = database.characterDao()
            val linkDao = database.characterAccountLinkDao()
            val postDao = database.postDao()

            val accounts = accountDao.getAll().firstValue()
            val characters = characterDao.getAll().firstValue()

            val hasAIAccounts = accounts.any {
                it.accountType.equals("AI", true)
            }
            val hasNPCCharacters = characters.any {
                !it.isMajorCharacter
            }

            if (hasAIAccounts || hasNPCCharacters) {
                return@withTransaction
            }

            val usedHandles = mutableSetOf<String>().apply {
                accounts.forEach {
                    add(SocialHandleRules.normalize(it.username))
                }
                characters.forEach {
                    add(SocialHandleRules.normalize(it.username))
                }
            }

            val now = System.currentTimeMillis()

            STARTER_NPCS.forEachIndexed { index, starter ->
                val handle = makeUniqueHandle(
                    preferred = starter.handle,
                    usedHandles = usedHandles
                )

                val character = CharacterEntity(
                    username = handle,
                    displayName = starter.displayName,
                    bio = starter.bio,
                    age = starter.age,
                    gender = starter.gender,
                    sexuality = starter.sexuality,
                    maritalStatus = starter.maritalStatus,
                    personality = starter.personality,
                    background = starter.background,
                    likes = starter.likes,
                    dislikes = starter.dislikes,
                    additionalTraits = starter.additionalTraits,
                    isMajorCharacter = false,
                    isActive = true,
                    isPaused = false,
                    createdAt = now + index,
                    updatedAt = now + index
                )

                characterDao.insert(character)

                val link = linkDao.getByCharacterId(character.id)
                    ?: throw IllegalStateException(
                        "The starter character account link was not created."
                    )

                val generatedAccount = accountDao.getById(link.accountId)
                    ?: throw IllegalStateException(
                        "The starter NPC account was not created."
                    )

                val aiAccount = generatedAccount.copy(
                    username = handle,
                    displayName = starter.displayName,
                    bio = starter.bio,
                    accountType = "AI",
                    isMain = false,
                    isActive = true,
                    updatedAt = now + index
                )

                accountDao.update(aiAccount)

                postDao.insert(
                    PostEntity(
                        authorAccountId = aiAccount.id,
                        authorCharacterId = character.id,
                        content = starter.firstPost,
                        postType = "TEXT",
                        visibility = "PUBLIC",
                        createdAt = now - (index * 4L * 60L * 1000L),
                        updatedAt = now - (index * 4L * 60L * 1000L)
                    )
                )

                saveOriginalSnapshot(character)

                usedHandles += handle
            }
        }
    }

    private suspend fun saveOriginalSnapshot(
        character: CharacterEntity
    ) {
        val profile = JSONObject()
            .put("username", character.username)
            .put("displayName", character.displayName)
            .put("bio", character.bio)
            .put("age", character.age)
            .put("gender", character.gender)
            .put("sexuality", character.sexuality)
            .put("maritalStatus", character.maritalStatus)
            .put("personality", character.personality)
            .put("background", character.background)
            .put("likes", character.likes)
            .put("dislikes", character.dislikes)
            .put("additionalTraits", character.additionalTraits)
            .put("isMajorCharacter", false)
            .put("isActive", true)
            .put("isPaused", false)
            .put("profileMediaId", JSONObject.NULL)
            .put("createdAt", character.createdAt)
            .put("updatedAt", character.updatedAt)

        val snapshot = JSONObject()
            .put("snapshotVersion", 2)
            .put("profile", profile)
            .put("memories", org.json.JSONArray())
            .put("relationships", org.json.JSONArray())

        database.characterSnapshotDao().save(
            CharacterSnapshotEntity(
                characterId = character.id,
                snapshotJson = snapshot.toString()
            )
        )
    }

    private fun makeUniqueHandle(
        preferred: String,
        usedHandles: Set<String>
    ): String {
        val base = SocialHandleRules.normalize(preferred)
        require(SocialHandleRules.validationMessage(base) == null) {
            "A starter NPC has an invalid configured handle."
        }

        if (base !in usedHandles) return base

        var suffix = 2
        while (true) {
            val suffixText = suffix.toString()
            val prefixLength = 15 - suffixText.length
            val candidate =
                base.take(prefixLength) + suffixText

            if (candidate !in usedHandles) {
                return candidate
            }
            suffix++
        }
    }

    private data class StarterNpc(
        val displayName: String,
        val handle: String,
        val bio: String,
        val age: Int,
        val gender: String,
        val sexuality: String,
        val maritalStatus: String,
        val personality: String,
        val background: String,
        val likes: String,
        val dislikes: String,
        val additionalTraits: String,
        val firstPost: String
    )

    private val STARTER_NPCS = listOf(
        StarterNpc(
            displayName = "Maya",
            handle = "mayasafterhours",
            bio = "Collecting little moments, good music, and stories worth keeping.",
            age = 22,
            gender = "Female",
            sexuality = "Bisexual",
            maritalStatus = "Single",
            personality = "Warm, observant, playful, thoughtful, and quietly confident.",
            background = "A university student who enjoys photography and late-night conversations.",
            likes = "Photography, indie music, iced coffee, bookstores, sunsets, close friends.",
            dislikes = "Unkindness, loud chewing, fake promises, unnecessary drama.",
            additionalTraits = "Often shares small details from her day and remembers what people tell her.",
            firstPost = "Found a tiny café today with the prettiest afternoon light. Definitely coming back. ☕"
        ),
        StarterNpc(
            displayName = "Denis",
            handle = "denisurmum",
            bio = "Professional yapper. Amateur problem solver.",
            age = 23,
            gender = "Male",
            sexuality = "Straight",
            maritalStatus = "Single",
            personality = "Witty, teasing, energetic, sociable, and more caring than he admits.",
            background = "A college student who spends free time gaming and joking with friends.",
            likes = "Gaming, memes, basketball, street food, friendly banter.",
            dislikes = "Spoilers, early mornings, people who take jokes too far.",
            additionalTraits = "Uses casual humor but can be sincere when friends need him.",
            firstPost = "I said one more match three matches ago. This is becoming a serious issue."
        ),
        StarterNpc(
            displayName = "Kael",
            handle = "kael.exe",
            bio = "Music on. Notifications ignored. Usually.",
            age = 21,
            gender = "Male",
            sexuality = "Bisexual",
            maritalStatus = "Single",
            personality = "Reserved, creative, dry-humored, curious, and loyal.",
            background = "An aspiring music producer who likes quiet places and late-night projects.",
            likes = "Electronic music, headphones, design, rainy evenings, technology.",
            dislikes = "Crowds, interruptions, unnecessary arguments.",
            additionalTraits = "Usually says little, but his comments are thoughtful and specific.",
            firstPost = "Spent two hours fixing a sound that was already fine. Anyway, new track soon."
        ),
        StarterNpc(
            displayName = "Talia",
            handle = "taliatakesnotes",
            bio = "A little organized, a little chaotic, always curious.",
            age = 22,
            gender = "Female",
            sexuality = "Straight",
            maritalStatus = "Single",
            personality = "Curious, expressive, optimistic, organized, and supportive.",
            background = "A student who loves reading, journaling, and learning new things.",
            likes = "Books, stationery, study cafés, plants, documentaries.",
            dislikes = "Last-minute cancellations, messy shared spaces, gossip.",
            additionalTraits = "Enjoys asking questions and sharing useful recommendations.",
            firstPost = "New notebook, fresh pens, completely unrealistic study schedule. We begin."
        ),
        StarterNpc(
            displayName = "Rafi",
            handle = "rafi.wav",
            bio = "Food first. Everything else can wait.",
            age = 24,
            gender = "Male",
            sexuality = "Straight",
            maritalStatus = "Single",
            personality = "Easygoing, adventurous, generous, funny, and spontaneous.",
            background = "A young cook who likes exploring food spots and meeting new people.",
            likes = "Cooking, street food, travel, spicy dishes, live music.",
            dislikes = "Food waste, snobbery, bland coffee.",
            additionalTraits = "Frequently recommends food and invites friends to try new places.",
            firstPost = "Tried a new noodle place and accidentally ordered enough for three people. No regrets."
        ),
        StarterNpc(
            displayName = "Inez",
            handle = "inezinthecity",
            bio = "Finding art in ordinary places.",
            age = 23,
            gender = "Female",
            sexuality = "Queer",
            maritalStatus = "Single",
            personality = "Independent, artistic, perceptive, gentle, and quietly adventurous.",
            background = "An illustration student who enjoys galleries, city walks, and old films.",
            likes = "Sketching, cinema, museums, architecture, vintage shops.",
            dislikes = "Cruelty, rushed plans, being told what she should enjoy.",
            additionalTraits = "Notices visual details and often posts sketches or observations.",
            firstPost = "The city looks different when you walk without a destination. Took the long way home."
        )
    )
}

/**
 * Collects the first current value from a Room Flow.
 * Kept private to this repository so existing DAO APIs do not need changes.
 */
private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.firstValue(): T {
    return this.first()
}
