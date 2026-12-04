package com.socialsim.app.data.repository

import com.socialsim.app.data.dao.CharacterDao
import com.socialsim.app.data.dao.CharacterSnapshotDao
import com.socialsim.app.data.entity.CharacterEntity
import com.socialsim.app.data.entity.CharacterSnapshotEntity
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class CharacterRepository(
    private val characterDao: CharacterDao,
    private val snapshotDao: CharacterSnapshotDao
) {
    val allCharacters: Flow<List<CharacterEntity>> =
        characterDao.getAll()

    val majorCharacters: Flow<List<CharacterEntity>> =
        characterDao.getMajorCharacters()

    val npcs: Flow<List<CharacterEntity>> =
        characterDao.getNPCs()

    val pausedCharacters: Flow<List<CharacterEntity>> =
        characterDao.getPausedCharacters()

    suspend fun getCharacter(id: String): CharacterEntity? {
        return characterDao.getById(id)
    }

    suspend fun createCharacter(character: CharacterEntity) {
        characterDao.insert(character)
    }

    suspend fun updateCharacter(character: CharacterEntity) {
        characterDao.update(
            character.copy(updatedAt = System.currentTimeMillis())
        )
    }

    suspend fun deleteCharacter(character: CharacterEntity) {
        characterDao.delete(character)
    }

    suspend fun setCharacterPaused(
        characterId: String,
        paused: Boolean
    ) {
        characterDao.setPaused(
            id = characterId,
            paused = paused
        )
    }

    /**
     * Saves the immutable starting point for a newly created character.
     *
     * The current Character Creator creates a character before any memories
     * or relationships can be attached. The empty arrays are therefore the
     * exact initial memory and relationship state for that creation flow.
     */
    suspend fun saveCreationSnapshot(
        characterId: String,
        snapshotJson: String
    ) {
        val profile = JSONObject(snapshotJson)

        val completeSnapshot = JSONObject()
            .put("snapshotVersion", 2)
            .put("profile", profile)
            .put("memories", JSONArray())
            .put("relationships", JSONArray())

        val snapshot = CharacterSnapshotEntity(
            characterId = characterId,
            snapshotJson = completeSnapshot.toString()
        )

        snapshotDao.save(snapshot)
    }

    suspend fun getCreationSnapshot(
        characterId: String
    ): CharacterSnapshotEntity? {
        return snapshotDao.getForCharacter(characterId)
    }

    suspend fun deleteCreationSnapshot(characterId: String) {
        snapshotDao.deleteForCharacter(characterId)
    }
}
