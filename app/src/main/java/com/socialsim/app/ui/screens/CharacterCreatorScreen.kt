package com.socialsim.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.socialsim.app.ai.importer.CharacterImportParser
import com.socialsim.app.ai.importer.CharacterImportValidator
import com.socialsim.app.data.AppDatabase
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.repository.CharacterHandleRepository
import com.socialsim.app.data.repository.CharacterRepository
import com.socialsim.app.data.repository.ProfileAppearanceRepository
import com.socialsim.app.data.validation.CharacterValidator
import com.socialsim.app.ui.components.ProfilePicturePreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

@Composable
fun CharacterCreatorScreen(
    characterId: String? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val database = remember(context) {
        AppDatabase.getDatabase(context)
    }

    val characterRepository = remember(database) {
        CharacterRepository(
            characterDao = database.characterDao(),
            snapshotDao = database.characterSnapshotDao()
        )
    }

    val handleRepository = remember(database) {
        CharacterHandleRepository(database)
    }

    val appearanceRepository = remember(context, database) {
        ProfileAppearanceRepository(context, database)
    }

    var isMajorCharacter by remember(characterId) {
        mutableStateOf(true)
    }
    var username by remember(characterId) {
        mutableStateOf("")
    }
    var displayName by remember(characterId) {
        mutableStateOf("")
    }
    var age by remember(characterId) {
        mutableStateOf("18")
    }
    var bio by remember(characterId) {
        mutableStateOf("")
    }
    var gender by remember(characterId) {
        mutableStateOf("")
    }
    var sexuality by remember(characterId) {
        mutableStateOf("")
    }
    var maritalStatus by remember(characterId) {
        mutableStateOf("")
    }
    var personality by remember(characterId) {
        mutableStateOf("")
    }
    var background by remember(characterId) {
        mutableStateOf("")
    }
    var likes by remember(characterId) {
        mutableStateOf("")
    }
    var dislikes by remember(characterId) {
        mutableStateOf("")
    }
    var additionalTraits by remember(characterId) {
        mutableStateOf("")
    }

    var originalCharacter by remember(characterId) {
        mutableStateOf<CharacterEntity?>(null)
    }
    var newlyCreatedCharacterId by remember(characterId) {
        mutableStateOf<String?>(null)
    }
    var needsCreationSnapshot by remember(characterId) {
        mutableStateOf(false)
    }

    var selectedProfileUri by remember(characterId) {
        mutableStateOf<Uri?>(null)
    }
    var existingProfileImagePath by remember(characterId) {
        mutableStateOf<String?>(null)
    }
    var visualAppearance by remember(characterId) {
        mutableStateOf("")
    }

    var isLoading by remember(characterId) {
        mutableStateOf(characterId != null)
    }
    var isSaving by remember {
        mutableStateOf(false)
    }
    var isImporting by remember {
        mutableStateOf(false)
    }
    var message by remember {
        mutableStateOf<String?>(null)
    }
    var importNotice by remember {
        mutableStateOf<String?>(null)
    }

    val profilePicturePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedProfileUri = uri
            message = null
        }
    }

    val importPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isImporting = true
                message = null
                importNotice = "Reading character file..."

                try {
                    val fileName = context.contentResolver.query(
                        uri,
                        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            cursor.getString(0)
                        } else {
                            "character.json"
                        }
                    } ?: "character.json"

                    val imported = withContext(Dispatchers.IO) {
                        CharacterImportParser.parse(
                            context,
                            uri,
                            fileName
                        )
                    }

                    val validation =
                        CharacterImportValidator.validate(imported)

                    if (!validation.isValid) {
                        message = validation.errors.joinToString("\n")
                        importNotice =
                            "The file was read, but some required information needs attention."
                    } else {
                        username = imported.username
                        displayName = imported.displayName
                        age = (imported.age ?: 18).toString()
                        bio = imported.bio
                        gender = imported.gender
                        sexuality = imported.sexuality
                        maritalStatus = imported.maritalStatus
                        personality = imported.personality
                        background = imported.background
                        likes = imported.likes
                        dislikes = imported.dislikes
                        additionalTraits = imported.additionalTraits
                        isMajorCharacter = true

                        importNotice = buildString {
                            append(
                                "Imported as ${imported.sourceFormat}. " +
                                    "Review and edit every field before saving."
                            )

                            if (validation.warnings.isNotEmpty()) {
                                append("\n\n")
                                append(validation.warnings.joinToString("\n"))
                            }
                        }

                        message = null
                    }
                } catch (exception: Exception) {
                    importNotice = null
                    message = exception.message
                        ?: "Could not import this character file."
                } finally {
                    isImporting = false
                }
            }
        }
    }

    LaunchedEffect(characterId) {
        if (characterId != null) {
            try {
                val character =
                    characterRepository.getCharacter(characterId)

                if (character == null) {
                    message = "This character could not be found."
                } else {
                    originalCharacter = character
                    isMajorCharacter = character.isMajorCharacter
                    username = character.username
                    displayName = character.displayName
                    age = character.age.toString()
                    bio = character.bio
                    gender = character.gender
                    sexuality = character.sexuality
                    maritalStatus = character.maritalStatus
                    personality = character.personality
                    background = character.background
                    likes = character.likes
                    dislikes = character.dislikes
                    additionalTraits = character.additionalTraits

                    existingProfileImagePath =
                        appearanceRepository.getCharacterProfileImagePath(
                            character.id
                        )

                    visualAppearance =
                        appearanceRepository.getCharacterAppearanceDescription(
                            character.id
                        )
                }
            } catch (exception: Exception) {
                message = exception.message
                    ?: "Could not load this character."
            }

            isLoading = false
        }
    }

    fun randomizeCharacter() {
        val names = listOf(
            "Alex Morgan",
            "Sofia Bennett",
            "Ethan Parker",
            "Mia Carter",
            "Lucas Hayes",
            "Isabella Reed",
            "Noah Brooks",
            "Chloe Bennett",
            "Adrian Cole",
            "Amelia Rose"
        )

        val personalities = listOf(
            "Friendly, playful, curious, and outgoing",
            "Quiet, thoughtful, observant, and gentle",
            "Confident, ambitious, protective, and loyal",
            "Sarcastic, witty, mischievous, and energetic",
            "Calm, mature, patient, and understanding",
            "Shy at first, affectionate, and sensitive"
        )

        val backgrounds = listOf(
            "Grew up in a close-knit family and enjoys meeting new people.",
            "Moved to a new city to start a different chapter in life.",
            "Has always been independent and enjoys discovering new things.",
            "Comes from a creative background and loves personal expression.",
            "Values friendship and hopes to build meaningful connections."
        )

        val interests = listOf(
            "Music, movies, photography, and traveling",
            "Reading, coffee, gaming, and late-night conversations",
            "Sports, fitness, cooking, and outdoor adventures",
            "Art, fashion, shopping, and exploring new places",
            "Technology, gaming, music, and spending time with friends"
        )

        displayName = names.random()
        username = "character_${UUID.randomUUID().toString().take(6)}"
        age = Random.nextInt(18, 36).toString()
        bio = "Just someone looking for new experiences and meaningful connections."

        gender = listOf("Woman", "Man", "Non-binary").random()
        sexuality = listOf(
            "Straight",
            "Bisexual",
            "Gay",
            "Lesbian",
            "Pansexual",
            "Prefer not to say"
        ).random()
        maritalStatus = listOf(
            "Single",
            "In a relationship",
            "Married",
            "Complicated"
        ).random()

        personality = personalities.random()
        background = backgrounds.random()
        likes = interests.random()

        dislikes = listOf(
            "Dishonesty, unnecessary drama, and disrespect",
            "Being ignored, rude behavior, and broken promises",
            "Crowded places, negativity, and unfair treatment",
            "Boredom, dishonesty, and people who judge others"
        ).random()

        additionalTraits = listOf(
            "Enjoys spontaneous adventures and meaningful conversations.",
            "Has a playful sense of humor and remembers small details.",
            "Can be stubborn sometimes but cares deeply about friends.",
            "Enjoys quiet moments but also loves occasional excitement."
        ).random()

        message = "Random character generated. You can edit every field."
        importNotice = null
    }

    fun saveCharacter() {
        val parsedAge = age.toIntOrNull()

        if (parsedAge == null) {
            message = "Age must be a valid number."
            return
        }

        val validation = CharacterValidator.validate(
            username = username.trim(),
            displayName = displayName.trim(),
            age = parsedAge
        )

        if (!validation.isValid) {
            message = validation.errors.joinToString("\n")
            return
        }

        val targetId = characterId ?: newlyCreatedCharacterId

        if (targetId != null && originalCharacter == null) {
            message =
                "The original character could not be loaded. Nothing was saved."
            return
        }

        scope.launch {
            isSaving = true
            message = "Saving character..."

            try {
                val isFirstCreation = targetId == null

                val character = if (targetId == null) {
                    CharacterEntity(
                        username = username.trim(),
                        displayName = displayName.trim(),
                        age = parsedAge,
                        bio = bio.trim(),
                        gender = gender.trim(),
                        sexuality = sexuality.trim(),
                        maritalStatus = maritalStatus.trim(),
                        personality = personality.trim(),
                        background = background.trim(),
                        likes = likes.trim(),
                        dislikes = dislikes.trim(),
                        additionalTraits = additionalTraits.trim(),
                        isMajorCharacter = isMajorCharacter
                    )
                } else {
                    originalCharacter!!.copy(
                        username = username.trim(),
                        displayName = displayName.trim(),
                        age = parsedAge,
                        bio = bio.trim(),
                        gender = gender.trim(),
                        sexuality = sexuality.trim(),
                        maritalStatus = maritalStatus.trim(),
                        personality = personality.trim(),
                        background = background.trim(),
                        likes = likes.trim(),
                        dislikes = dislikes.trim(),
                        additionalTraits = additionalTraits.trim(),
                        isMajorCharacter = isMajorCharacter
                    )
                }

                if (isFirstCreation) {
                    handleRepository.createCharacter(character)
                    newlyCreatedCharacterId = character.id
                    needsCreationSnapshot = true
                } else {
                    handleRepository.updateCharacter(character)
                }

                val savedCharacter =
                    appearanceRepository.saveCharacterProfile(
                        characterId = character.id,
                        photoUri = selectedProfileUri,
                        appearanceDescription = visualAppearance
                    )

                selectedProfileUri = null
                existingProfileImagePath =
                    appearanceRepository.getCharacterProfileImagePath(
                        character.id
                    )

                val freshCharacter =
                    database.characterDao().getById(character.id)
                        ?: savedCharacter

                originalCharacter = freshCharacter

                if (needsCreationSnapshot) {
                    characterRepository.saveCreationSnapshot(
                        characterId = freshCharacter.id,
                        snapshotJson = createCharacterSnapshot(freshCharacter)
                    )
                    needsCreationSnapshot = false
                }

                isSaving = false
                onBack()
            } catch (exception: Exception) {
                message = exception.message
                    ?: "Could not save this character."
                isSaving = false
            }
        }
    }

    if (isLoading) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator()
            Text("Loading character...")
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeading(
            title = if (characterId == null) {
                "Create Character"
            } else {
                "Edit Character"
            },
            subtitle = "Build a character for your SocialSim world"
        )

        if (characterId == null && newlyCreatedCharacterId == null) {
            Text(
                text = "Import an existing character",
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = "Supported files: SillyTavern/TavernAI V1 and V2 JSON cards, SocialSim JSON, and plain-text TXT.",
                style = MaterialTheme.typography.bodySmall
            )

            OutlinedButton(
                onClick = {
                    importPicker.launch(
                        arrayOf(
                            "application/json",
                            "text/plain",
                            "text/*",
                            "*/*"
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isSaving && !isImporting
            ) {
                Text(
                    if (isImporting) {
                        "Importing..."
                    } else {
                        "Choose JSON or TXT File"
                    }
                )
            }

            if (isImporting) {
                CircularProgressIndicator()
            }

            importNotice?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Text(
            text = "Character type",
            style = MaterialTheme.typography.titleMedium
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isMajorCharacter) {
                Button(
                    onClick = { isMajorCharacter = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Major Character")
                }
            } else {
                OutlinedButton(
                    onClick = { isMajorCharacter = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Major Character")
                }
            }

            if (!isMajorCharacter) {
                Button(
                    onClick = { isMajorCharacter = false },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("NPC")
                }
            } else {
                OutlinedButton(
                    onClick = { isMajorCharacter = false },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("NPC")
                }
            }
        }

        Text(
            text = "Basic profile",
            style = MaterialTheme.typography.titleLarge
        )

        CreatorField(
            label = "Username",
            value = username,
            onValueChange = { username = it },
            singleLine = true
        )

        Text(
            text = "Use a unique handle: lowercase letters, numbers, dots, or underscores. Up to 15 characters.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        CreatorField(
            label = "Display name",
            value = displayName,
            onValueChange = { displayName = it },
            singleLine = true
        )

        CreatorField(
            label = "Age",
            value = age,
            onValueChange = { age = it },
            singleLine = true,
            keyboardType = KeyboardType.Number
        )

        CreatorField(
            label = "Bio",
            value = bio,
            onValueChange = { bio = it },
            minLines = 2
        )

        Text(
            text = "Profile picture",
            style = MaterialTheme.typography.titleLarge
        )

        ProfilePicturePreview(
            displayName = displayName,
            imageUri = selectedProfileUri,
            imagePath = existingProfileImagePath
        )

        OutlinedButton(
            onClick = {
                profilePicturePicker.launch(
                    PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageOnly
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isSaving && !isImporting
        ) {
            Text(
                if (selectedProfileUri != null || existingProfileImagePath != null) {
                    "Choose a Different Picture"
                } else {
                    "Choose Profile Picture"
                }
            )
        }

        Text(
            text = "Visual appearance",
            style = MaterialTheme.typography.titleMedium
        )

        CreatorField(
            label = "Describe how this character looks",
            value = visualAppearance,
            onValueChange = { visualAppearance = it },
            minLines = 3
        )

        Text(
            text = "Write details such as hair, eyes, face, clothing style, and other visible features. This description is saved privately and can be used later when Local Dream creates roleplay images.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            text = "Personal identity",
            style = MaterialTheme.typography.titleLarge
        )

        CreatorField(
            label = "Gender",
            value = gender,
            onValueChange = { gender = it }
        )

        CreatorField(
            label = "Sexuality",
            value = sexuality,
            onValueChange = { sexuality = it }
        )

        CreatorField(
            label = "Marital status",
            value = maritalStatus,
            onValueChange = { maritalStatus = it }
        )

        Text(
            text = "Personality and background",
            style = MaterialTheme.typography.titleLarge
        )

        CreatorField(
            label = "Personality",
            value = personality,
            onValueChange = { personality = it },
            minLines = 3
        )

        CreatorField(
            label = "Background",
            value = background,
            onValueChange = { background = it },
            minLines = 3
        )

        Text(
            text = "Preferences and traits",
            style = MaterialTheme.typography.titleLarge
        )

        CreatorField(
            label = "Likes",
            value = likes,
            onValueChange = { likes = it },
            minLines = 2
        )

        CreatorField(
            label = "Dislikes",
            value = dislikes,
            onValueChange = { dislikes = it },
            minLines = 2
        )

        CreatorField(
            label = "Additional traits",
            value = additionalTraits,
            onValueChange = { additionalTraits = it },
            minLines = 3
        )

        OutlinedButton(
            onClick = { randomizeCharacter() },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isSaving && !isImporting
        ) {
            Text("Randomize Character")
        }

        message?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Button(
            onClick = { saveCharacter() },
            modifier = Modifier.fillMaxWidth(),
            enabled = !isSaving && !isImporting
        ) {
            Text(
                if (isSaving) {
                    "Saving..."
                } else if (characterId == null) {
                    "Create Character"
                } else {
                    "Save Changes"
                }
            )
        }

        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth(),
            enabled = !isSaving && !isImporting
        ) {
            Text("Cancel")
        }
    }
}

@Composable
private fun CreatorField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean = false,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType
        )
    )
}

private fun createCharacterSnapshot(
    character: CharacterEntity
): String {
    return JSONObject()
        .put("id", character.id)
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
        .put("isMajorCharacter", character.isMajorCharacter)
        .put("isActive", character.isActive)
        .put("isPaused", character.isPaused)
        .put("profileMediaId", character.profileMediaId)
        .put("createdAt", character.createdAt)
        .put("updatedAt", character.updatedAt)
        .toString()
}
