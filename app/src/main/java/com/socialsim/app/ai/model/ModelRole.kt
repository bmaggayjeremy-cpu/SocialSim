package com.socialsim.app.ai.model

enum class ModelRole(
    val displayName: String,
    val description: String,
    val usesGguf: Boolean
) {
    MAJOR_SOCIAL(
        displayName = "Major Character Social AI",
        description = "Handles major characters and their social activities.",
        usesGguf = true
    ),

    NPC_SOCIAL(
        displayName = "NPC Social AI",
        description = "Handles NPC characters and lighter social activities.",
        usesGguf = true
    ),

    ROLEPLAY(
        displayName = "Roleplay AI",
        description = "Handles dedicated roleplay scenes and interactions.",
        usesGguf = true
    ),

    IMAGE_GENERATION(
        displayName = "Image Generation AI",
        description = "Connects to the optional Local Dream image service.",
        usesGguf = false
    )
}
