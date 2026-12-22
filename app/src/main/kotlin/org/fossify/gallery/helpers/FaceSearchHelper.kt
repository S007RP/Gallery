package org.fossify.gallery.helpers

import android.content.Context
import org.fossify.gallery.databases.FaceDatabase
import org.fossify.gallery.databases.SavedFace

class FaceSearchHelper(context: Context) {
    private val dao = FaceDatabase.getInstance(context).savedFaceDao()
    private val embeddingHelper = FaceEmbeddingHelper(context)

    suspend fun isImageScanned(path: String): Boolean {
        return dao.countByPath(path) > 0
    }

    suspend fun clearAllFaces() {
        dao.clearAll()
    }

    suspend fun saveFace(
        imagePath: String,
        personName: String = "অজানা মানুষ",
        faceInfo: String = "",
        embedding: FloatArray? = null
    ): SavedFace {
        val embeddingString = embedding?.joinToString(",") ?: ""
        var finalName = personName
        var finalPersonId = 0

        if (embedding != null && embedding.isNotEmpty()) {
            val allFaces = dao.getAllFaces()
            var bestScore = -1f
            var bestFace: SavedFace? = null

            for (saved in allFaces) {
                if (saved.embedding.isBlank()) continue
                val oldEmbedding = saved.embedding
                    .split(",")
                    .mapNotNull { it.toFloatOrNull() }
                    .toFloatArray()
                if (oldEmbedding.size != embedding.size) continue
                val score = embeddingHelper.cosineSimilarity(embedding, oldEmbedding)
                if (score > bestScore) {
                    bestScore = score
                    bestFace = saved
                }
            }

            if (bestFace != null && bestScore >= 0.70f) {
                finalPersonId = if (bestFace.personId > 0) {
                    bestFace.personId
                } else {
                    bestFace.id.toInt()
                }
                if (finalName.isBlank() || finalName == "অজানা মানুষ") {
                    if (bestFace.personName.isNotBlank()) {
                        finalName = bestFace.personName
                    }
                }
            } else {
                finalPersonId = dao.getMaxPersonId() + 1
            }
        }

        val newFace = SavedFace(
            imagePath = imagePath,
            personName = finalName,
            faceInfo = faceInfo,
            embedding = embeddingString,
            personId = finalPersonId
        )
        val newId = dao.insertFace(newFace)
        return newFace.copy(id = newId)
    }

    suspend fun searchByName(name: String): List<SavedFace> {
        return dao.searchByName(name)
    }

    suspend fun renameFace(id: Long, newName: String) {
        dao.updateName(id, newName)
    }

    suspend fun renamePerson(personId: Int, newName: String) {
        dao.updateNameByPersonId(personId, newName)
    }
}
