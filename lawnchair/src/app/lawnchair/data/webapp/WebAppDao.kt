package app.lawnchair.data.webapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WebAppDao {
    @Query("SELECT * FROM WebApps ORDER BY installedAt ASC")
    suspend fun getAll(): List<WebAppEntity>

    @Query("SELECT * FROM WebApps ORDER BY installedAt ASC")
    fun getAllFlow(): Flow<List<WebAppEntity>>

    @Query("SELECT * FROM WebApps WHERE id = :id AND userSerial = :userSerial LIMIT 1")
    suspend fun getById(id: String, userSerial: Long): WebAppEntity?

    @Query(
        "SELECT * FROM WebApps WHERE sourcePackage = :sourcePackage AND shortcutId = :shortcutId AND userSerial = :userSerial LIMIT 1",
    )
    suspend fun getByShortcut(
        sourcePackage: String,
        shortcutId: String,
        userSerial: Long,
    ): WebAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WebAppEntity)

    @Query("DELETE FROM WebApps WHERE id = :id AND userSerial = :userSerial")
    suspend fun deleteById(id: String, userSerial: Long)

    @Query("DELETE FROM WebApps WHERE sourcePackage = :sourcePackage AND userSerial = :userSerial")
    suspend fun deleteBySourcePackage(sourcePackage: String, userSerial: Long)
}
