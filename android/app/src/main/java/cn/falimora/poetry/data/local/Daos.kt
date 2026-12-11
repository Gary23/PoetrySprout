package cn.falimora.poetry.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PoemDao {
    @Query("SELECT * FROM poems WHERE deletedAtMs IS NULL ORDER BY updatedAtMs DESC")
    fun observeActivePoems(): Flow<List<PoemEntity>>

    @Query("SELECT * FROM poems WHERE deletedAtMs IS NULL")
    suspend fun getAllActivePoems(): List<PoemEntity>

    @Query("SELECT * FROM poems WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PoemEntity?

    @Query("SELECT * FROM poems WHERE presetCode = :code LIMIT 1")
    suspend fun getByPresetCode(code: String): PoemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(poem: PoemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(poems: List<PoemEntity>)
}

@Dao
interface ReviewLogDao {
    @Query("SELECT * FROM review_logs WHERE revertedAtMs IS NULL ORDER BY reviewedAtMs DESC")
    fun observeAllValidLogs(): Flow<List<ReviewLogEntity>>

    @Query("SELECT * FROM review_logs WHERE poemId = :poemId AND revertedAtMs IS NULL ORDER BY reviewedAtMs ASC")
    suspend fun getLogsForPoem(poemId: String): List<ReviewLogEntity>

    @Query("SELECT * FROM review_logs WHERE poemId = :poemId AND revertedAtMs IS NULL ORDER BY reviewedAtMs DESC LIMIT 1")
    suspend fun getLatestValidLog(poemId: String): ReviewLogEntity?

    @Query("SELECT * FROM review_logs WHERE synced = 0 AND revertedAtMs IS NULL ORDER BY reviewedAtMs ASC")
    suspend fun getUnsyncedLogs(): List<ReviewLogEntity>

    @Query("SELECT DISTINCT poemId FROM review_logs WHERE synced = 0 AND revertedAtMs IS NULL")
    suspend fun getPendingPoemIds(): List<String>

    @Query("SELECT clientEventId FROM review_logs")
    suspend fun getAllClientEventIds(): List<String>

    @Query("UPDATE review_logs SET revertedAtMs = :revertedAtMs WHERE clientEventId = :clientEventId AND revertedAtMs IS NULL")
    suspend fun markRevertedByClientEventId(clientEventId: String, revertedAtMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ReviewLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logs: List<ReviewLogEntity>)

    @Query(
        "UPDATE review_logs SET effectiveRating = :effectiveRating, beforeSnapshotJson = :beforeJson, afterSnapshotJson = :afterJson WHERE id = :logId"
    )
    suspend fun updateLogSnapshots(logId: String, effectiveRating: String?, beforeJson: String, afterJson: String)

    @Query("UPDATE review_logs SET revertedAtMs = :revertedAtMs WHERE id = :logId")
    suspend fun markReverted(logId: String, revertedAtMs: Long)

    @Query("UPDATE review_logs SET synced = 1 WHERE clientEventId IN (:eventIds)")
    suspend fun markSynced(eventIds: List<String>)
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(settings: AppSettingsEntity)
}
