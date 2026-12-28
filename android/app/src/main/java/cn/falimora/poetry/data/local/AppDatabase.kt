package cn.falimora.poetry.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import cn.falimora.poetry.BuildConfig

@Database(
    entities = [
        PoemEntity::class,
        ReviewLogEntity::class,
        AppSettingsEntity::class,
        PoemIllustrationEntity::class
    ],
    version = 7,
    exportSchema = false
)
@TypeConverters(PoetryTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun poemDao(): PoemDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun poemIllustrationDao(): PoemIllustrationDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE poems ADD COLUMN relearnFuzzyStreak INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS poems_new (
                        id TEXT NOT NULL PRIMARY KEY,
                        presetCode TEXT,
                        title TEXT NOT NULL,
                        dynasty TEXT,
                        author TEXT,
                        contentLines TEXT NOT NULL,
                        pinyinLines TEXT NOT NULL,
                        translation TEXT,
                        tags TEXT NOT NULL,
                        weakLineIndices TEXT NOT NULL,
                        status TEXT NOT NULL,
                        pausedPrevStatus TEXT,
                        subPhase TEXT NOT NULL,
                        difficulty REAL NOT NULL,
                        stability REAL NOT NULL,
                        recoveryTargetS REAL,
                        startedAtMs INTEGER NOT NULL,
                        firstRecitedAtMs INTEGER,
                        lastReviewedAtMs INTEGER,
                        nextDueAtMs INTEGER,
                        graduatedAtMs INTEGER,
                        learningReadDays INTEGER NOT NULL,
                        learningReadCount INTEGER NOT NULL,
                        learningPeekCount INTEGER NOT NULL,
                        lastReadAtMs INTEGER,
                        lapseStreak INTEGER NOT NULL,
                        totalLapses INTEGER NOT NULL,
                        isLeech INTEGER NOT NULL,
                        version INTEGER NOT NULL,
                        deletedAtMs INTEGER,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    INSERT INTO poems_new (
                        id, presetCode, title, dynasty, author, contentLines, pinyinLines, translation,
                        tags, weakLineIndices, status, pausedPrevStatus, subPhase, difficulty, stability,
                        recoveryTargetS, startedAtMs, firstRecitedAtMs, lastReviewedAtMs, nextDueAtMs,
                        graduatedAtMs, learningReadDays, learningReadCount, learningPeekCount, lastReadAtMs,
                        lapseStreak, totalLapses, isLeech, version, deletedAtMs, updatedAtMs
                    )
                    SELECT
                        id, presetCode, title, dynasty, author, contentLines, pinyinLines, translation,
                        tags, weakLineIndices,
                        CASE
                            WHEN status = 'LEARNING' THEN 'LEARNING'
                            WHEN status = 'PAUSED' THEN 'PAUSED'
                            ELSE 'ACTIVE'
                        END AS status,
                        CASE
                            WHEN pausedPrevStatus IN ('REVIEWING', 'RELEARNING', 'MASTERED') THEN 'ACTIVE'
                            ELSE pausedPrevStatus
                        END AS pausedPrevStatus,
                        CASE
                            WHEN status = 'LEARNING' OR (status = 'PAUSED' AND pausedPrevStatus = 'LEARNING') THEN 'NONE'
                            WHEN (status = 'REVIEWING' OR (status = 'PAUSED' AND pausedPrevStatus = 'REVIEWING')) AND stage <= 1 THEN 'EARLY_1'
                            WHEN (status = 'REVIEWING' OR (status = 'PAUSED' AND pausedPrevStatus = 'REVIEWING')) AND stage = 2 THEN 'EARLY_2'
                            WHEN status = 'RELEARNING' OR (status = 'PAUSED' AND pausedPrevStatus = 'RELEARNING') THEN 'RECOVER'
                            ELSE 'NORMAL'
                        END AS subPhase,
                        MIN(8.5, MAX(1.5, ROUND((5.0 - (easeFactor - 2.0) * 4.0) * 100.0) / 100.0)) AS difficulty,
                        CASE
                            WHEN status = 'LEARNING' OR (status = 'PAUSED' AND pausedPrevStatus = 'LEARNING') THEN 0.0
                            WHEN status = 'RELEARNING' OR (status = 'PAUSED' AND pausedPrevStatus = 'RELEARNING') THEN 1.0
                            WHEN status = 'MASTERED' OR (status = 'PAUSED' AND pausedPrevStatus = 'MASTERED') THEN
                                CASE WHEN masteredCheckCount > 0 THEN 180.0 ELSE 110.0 END
                            WHEN stage <= 1 THEN 1.0
                            WHEN stage = 2 THEN 1.5
                            WHEN stage = 3 THEN 3.0
                            WHEN stage = 4 THEN 6.0
                            WHEN stage = 5 THEN 11.0
                            WHEN stage = 6 THEN 22.0
                            WHEN stage = 7 THEN 45.0
                            ELSE 70.0
                        END AS stability,
                        CASE
                            WHEN status = 'RELEARNING' OR (status = 'PAUSED' AND pausedPrevStatus = 'RELEARNING') THEN
                                CASE resumeStage
                                    WHEN 4 THEN 5.0
                                    WHEN 5 THEN 8.0
                                    WHEN 6 THEN 15.0
                                    WHEN 9 THEN 30.0
                                    ELSE 6.0
                                END
                            ELSE NULL
                        END AS recoveryTargetS,
                        startedAtMs, firstRecitedAtMs, lastReviewedAtMs, nextDueAtMs,
                        CASE
                            WHEN status = 'MASTERED'
                              OR (status = 'PAUSED' AND pausedPrevStatus = 'MASTERED')
                              OR ((status = 'RELEARNING' OR (status = 'PAUSED' AND pausedPrevStatus = 'RELEARNING')) AND resumeStage = 9)
                            THEN COALESCE(lastReviewedAtMs, firstRecitedAtMs, updatedAtMs)
                            ELSE NULL
                        END AS graduatedAtMs,
                        0, 0, 0, NULL,
                        lapseStreak, totalLapses, isLeech, version, deletedAtMs, updatedAtMs
                    FROM poems
                    """.trimIndent()
                )

                db.execSQL("DROP TABLE poems")
                db.execSQL("ALTER TABLE poems_new RENAME TO poems")

                db.execSQL("ALTER TABLE review_logs ADD COLUMN peekCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE review_logs ADD COLUMN effectiveRating TEXT")
                db.execSQL("ALTER TABLE review_logs ADD COLUMN cfgSnapshotJson TEXT")
                db.execSQL("ALTER TABLE review_logs ADD COLUMN starsAwarded INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS app_settings_new (
                        id INTEGER NOT NULL PRIMARY KEY,
                        childNickname TEXT NOT NULL,
                        totalStars INTEGER NOT NULL,
                        streakDays INTEGER NOT NULL,
                        lastActiveYmd TEXT,
                        dailyReviewCap INTEGER NOT NULL,
                        dayCutoffHour INTEGER NOT NULL,
                        targetRetention REAL NOT NULL,
                        maxIntervalDays INTEGER NOT NULL,
                        showPinyinByDefault INTEGER NOT NULL,
                        parentLockEnabled INTEGER NOT NULL,
                        ttsSpeed REAL NOT NULL,
                        serverBaseUrl TEXT NOT NULL,
                        lastSyncAtMs INTEGER
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    INSERT INTO app_settings_new (
                        id, childNickname, totalStars, streakDays, lastActiveYmd, dailyReviewCap,
                        dayCutoffHour, targetRetention, maxIntervalDays, showPinyinByDefault,
                        parentLockEnabled, ttsSpeed, serverBaseUrl, lastSyncAtMs
                    )
                    SELECT
                        id, childNickname, totalStars, streakDays, lastActiveYmd, dailyReviewCap,
                        dayCutoffHour, 0.93,
                        CASE WHEN spotCheckLaterDays BETWEEN 60 AND 365 THEN spotCheckLaterDays ELSE 180 END,
                        showPinyinByDefault,
                        parentLockEnabled, ttsSpeed, serverBaseUrl, lastSyncAtMs
                    FROM app_settings
                    """.trimIndent()
                )

                db.execSQL("DROP TABLE app_settings")
                db.execSQL("ALTER TABLE app_settings_new RENAME TO app_settings")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE app_settings ADD COLUMN parentGateEnabled INTEGER NOT NULL DEFAULT 1"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN settingsDirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN settingsUpdatedAtMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN settingsBaseRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN profileDirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN profileUpdatedAtMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN profileBaseRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN avatarLocalPath TEXT")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN avatarSha256 TEXT")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN avatarDirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN avatarUpdatedAtMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN avatarBaseRevision INTEGER NOT NULL DEFAULT 0")

                val nowMs = System.currentTimeMillis()
                // 若旧版已修改 7 个同步设置字段任一项，首次同步时以 baseRevision=0 快进上云，避免被服务端默认值覆盖
                db.execSQL(
                    """
                    UPDATE app_settings
                    SET settingsDirty = 1,
                        settingsUpdatedAtMs = ?,
                        settingsBaseRevision = 0
                    WHERE dailyReviewCap != 6
                       OR dayCutoffHour != 4
                       OR ABS(targetRetention - 0.93) > 0.001
                       OR maxIntervalDays != 180
                       OR showPinyinByDefault != 1
                       OR parentLockEnabled != 0
                       OR ABS(ttsSpeed - 0.85) > 0.001
                    """.trimIndent(),
                    arrayOf<Any>(nowMs)
                )
                // 若旧版已修改孩子昵称（且非已同步过的云端注册默认值「小诗童」），首次同步时快进上云
                db.execSQL(
                    """
                    UPDATE app_settings
                    SET profileDirty = 1,
                        profileUpdatedAtMs = ?,
                        profileBaseRevision = 0
                    WHERE TRIM(childNickname) != ''
                      AND childNickname != '乐乐'
                      AND NOT (childNickname = '小诗童' AND lastSyncAtMs IS NOT NULL)
                    """.trimIndent(),
                    arrayOf<Any>(nowMs)
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS poem_illustrations (
                        presetCode TEXT NOT NULL,
                        sceneIndex INTEGER NOT NULL,
                        lineIndex INTEGER NOT NULL,
                        captionText TEXT NOT NULL,
                        sha256 TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        width INTEGER NOT NULL,
                        height INTEGER NOT NULL,
                        manifestVersion INTEGER NOT NULL,
                        localPath TEXT,
                        PRIMARY KEY(presetCode, sceneIndex)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_poem_illustrations_presetCode ON poem_illustrations(presetCode)"
                )
                db.execSQL(
                    "ALTER TABLE app_settings ADD COLUMN illustrationManifestEtag TEXT"
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 备案后域名已启用 HTTPS，将仍指向旧 IP 明文入口的默认地址平滑迁移至新默认域名（保留用户自定义私有地址）
                db.execSQL(
                    """
                    UPDATE app_settings
                    SET serverBaseUrl = ?
                    WHERE serverBaseUrl IN ('http://47.105.114.38/poetry', 'http://47.105.114.38/poetry/')
                    """.trimIndent(),
                    arrayOf<Any>(BuildConfig.DEFAULT_SERVER_BASE_URL)
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "poetry_sprout.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
