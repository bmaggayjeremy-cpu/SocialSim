package com.socialsim.app.ai.memory

enum class MemoryType(
    val storageKey: String,
    val displayName: String,
    val description: String
) {
    RECENT_CONVERSATION(
        storageKey = "RECENT_CONVERSATION",
        displayName = "Recent Conversation",
        description = "Recent interactions and conversational context."
    ),

    PERMANENT(
        storageKey = "PERMANENT",
        displayName = "Permanent Memory",
        description = "Stable facts, preferences, and information about the character."
    ),

    RELATIONSHIP(
        storageKey = "RELATIONSHIP",
        displayName = "Relationship Memory",
        description = "Experiences and developments involving other characters or the user."
    ),

    IMPORTANT_EVENT(
        storageKey = "IMPORTANT_EVENT",
        displayName = "Important Events",
        description = "Meaningful events that should remain part of the character's history."
    ),

    USER_PINNED(
        storageKey = "USER_PINNED",
        displayName = "User-Pinned Memory",
        description = "Information deliberately preserved by the user."
    ),

    PRIVATE_DIARY(
        storageKey = "PRIVATE_DIARY",
        displayName = "Private Diary",
        description = "Private diary entries belonging to the character."
    );

    companion object {
        fun fromStorageKey(value: String): MemoryType? {
            return entries.firstOrNull {
                it.storageKey.equals(value, ignoreCase = true)
            }
        }
    }
}
