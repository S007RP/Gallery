package org.fossify.gallery.databases

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "faces_table")
data class SavedFace(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val imagePath: String,
    val personName: String = "",
    val faceInfo: String = "",
    val timeAdded: Long = System.currentTimeMillis(),
    val embedding: String = "",
    val personId: Int = 0
)

@Dao
interface SavedFaceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFace(face: SavedFace): Long

    @Query("SELECT * FROM faces_table ORDER BY timeAdded DESC")
    suspend fun getAllFaces(): List<SavedFace>

    @Query("SELECT * FROM faces_table WHERE personName LIKE '%' || :name || '%'")
    suspend fun searchByName(name: String): List<SavedFace>

    @Query("UPDATE faces_table SET personName = :newName WHERE id = :id")
    suspend fun updateName(id: Long, newName: String)

    @Query("UPDATE faces_table SET personName = :newName WHERE personId = :personId")
    suspend fun updateNameByPersonId(personId: Int, newName: String)

    @Query("SELECT COALESCE(MAX(personId), 0) FROM faces_table")
    suspend fun getMaxPersonId(): Int

    @Query("SELECT COUNT(*) FROM faces_table WHERE imagePath = :path")
    suspend fun countByPath(path: String): Int

    @Query("DELETE FROM faces_table")
    suspend fun clearAll()

    @Query("DELETE FROM faces_table WHERE imagePath = :path")
    suspend fun deleteByPath(path: String)
}

@Database(entities = [SavedFace::class], version = 2, exportSchema = false)
abstract class FaceDatabase : RoomDatabase() {
    abstract fun savedFaceDao(): SavedFaceDao

    companion object {
        @Volatile
        private var instance: FaceDatabase? = null

        fun getInstance(context: Context): FaceDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FaceDatabase::class.java,
                    "face_gallery_db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
        }
    }
}
