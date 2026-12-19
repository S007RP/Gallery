package org.fossify.gallery.helpers

import android.content.Context
import org.fossify.gallery.databases.FaceDatabase
import org.fossify.gallery.databases.SavedFace

class FaceSearchHelper(context: Context) {
    private val dao = FaceDatabase.getInstance(context).savedFaceDao()

    suspend fun saveFace(imagePath: String, personName: String = "", faceInfo: String = "") {
        dao.insertFace(SavedFace(imagePath = imagePath, personName = personName, faceInfo = faceInfo))
    }

    suspend fun searchByName(name: String): List<SavedFace> {
        return dao.searchByName(name)
    }

    suspend fun renameFace(id: Long, newName: String) {
        dao.updateName(id, newName)
    }
}
