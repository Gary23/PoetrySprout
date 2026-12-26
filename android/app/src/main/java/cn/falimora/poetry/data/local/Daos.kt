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

@Dao
interface PoemIllustrationDao {
    @Query("SELECT * FROM poem_illustrations WHERE presetCode = :presetCode ORDER BY sceneIndex ASC")
    fun observeByPresetCode(presetCode: String): Flow<List<PoemIllustrationEntity>>

    @Query("SELECT * FROM poem_illustrations WHERE presetCode = :presetCode ORDER BY sceneIndex ASC")
    suspend fun getByPresetCode(presetCode: String): List<PoemIllustrationEntity>

    @Query("SELECT * FROM poem_illustrations")
    suspend fun getAll(): List<PoemIllustrationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<PoemIllustrationEntity>)

    /** 仅当 sha256 仍匹配时回写 localPath，防止在途旧下载覆写已更新的新版本元数据 */
    @Query(
        "UPDATE poem_illustrations SET localPath = :localPath " +
            "WHERE presetCode = :presetCode AND sceneIndex = :sceneIndex AND sha256 = :sha256"
    )
    suspend fun updateLocalPathIfShaMatches(
        presetCode: String,
        sceneIndex: Int,
        sha256: String,
        localPath: String?
    )

    @Query("UPDATE poem_illustrations SET localPath = NULL WHERE localPath IN (:removedPaths)")
    suspend fun clearLocalPaths(removedPaths: List<String>)

    @Query("DELETE FROM poem_illustrations WHERE presetCode NOT IN (:activePresetCodes)")
    suspend fun deleteOutsidePresetCodes(activePresetCodes: List<String>)

    @Query("DELETE FROM poem_illustrations WHERE presetCode = :presetCode AND sceneIndex >= :frameCount")
    suspend fun deleteExcessFrames(presetCode: String, frameCount: Int)

    @Query("DELETE FROM poem_illustrations")
    suspend fun deleteAll()
}
