-- =============================================================================
-- 诗芽 PoetrySprout · 艾宾浩斯 -> 儿童定制版 FSRS（DSR）幂等事务迁移脚本
-- 执行顺序：
--   1. ./server/scripts/backup-postgres.sh
--   2. psql "$DATABASE_URL" -f server/api/scripts/migrate-to-fsrs.sql
--   3. cd server/api && npx prisma db push
-- =============================================================================

BEGIN;

-- 1. 确保新枚举与枚举值存在
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'ActiveSubPhase') THEN
    CREATE TYPE "ActiveSubPhase" AS ENUM ('NONE', 'EARLY_1', 'EARLY_2', 'NORMAL', 'RECOVER');
  END IF;
END $$;

ALTER TYPE "PoemStatus" ADD VALUE IF NOT EXISTS 'ACTIVE';
ALTER TYPE "ReviewRating" ADD VALUE IF NOT EXISTS 'READ_PRACTICE';

-- 提交枚举新增值（PostgreSQL 要求新枚举值在独立事务后才可用于 DML，
-- 若 psql 在单事务内报错 unsafe use of new value，请分段执行或使用 ::text 转换）
COMMIT;

BEGIN;

-- 2. 为 poems / poem_review_logs / user_settings 添加新列（幂等）
ALTER TABLE "Poem"
  ADD COLUMN IF NOT EXISTS "subPhase" "ActiveSubPhase" NOT NULL DEFAULT 'NONE',
  ADD COLUMN IF NOT EXISTS "difficulty" DOUBLE PRECISION NOT NULL DEFAULT 5.0,
  ADD COLUMN IF NOT EXISTS "stability" DOUBLE PRECISION NOT NULL DEFAULT 0.0,
  ADD COLUMN IF NOT EXISTS "recoveryTargetS" DOUBLE PRECISION,
  ADD COLUMN IF NOT EXISTS "graduatedAt" TIMESTAMP(3),
  ADD COLUMN IF NOT EXISTS "learningReadDays" INTEGER NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS "learningReadCount" INTEGER NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS "learningPeekCount" INTEGER NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS "lastReadAt" TIMESTAMP(3);

ALTER TABLE "PoemReviewLog"
  ADD COLUMN IF NOT EXISTS "peekCount" INTEGER NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS "effectiveRating" TEXT,
  ADD COLUMN IF NOT EXISTS "cfgSnapshot" JSONB,
  ADD COLUMN IF NOT EXISTS "starsAwarded" INTEGER NOT NULL DEFAULT 0;

ALTER TABLE "UserSetting"
  ADD COLUMN IF NOT EXISTS "targetRetention" DOUBLE PRECISION NOT NULL DEFAULT 0.93,
  ADD COLUMN IF NOT EXISTS "maxIntervalDays" INTEGER NOT NULL DEFAULT 180;

DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_name = 'UserSetting' AND column_name = 'spotCheckLaterDays'
  ) THEN
    UPDATE "UserSetting"
    SET "maxIntervalDays" = CASE
      WHEN "spotCheckLaterDays" BETWEEN 60 AND 365 THEN "spotCheckLaterDays"
      ELSE 180
    END;
  END IF;
END $$;

-- 3. 仅当旧列 stage 仍存在时，执行存量 Poem 确定性迁移
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_name = 'Poem' AND column_name = 'stage'
  ) THEN
    -- 3.1 计算 difficulty = clamp(round2(5.0 - (easeFactor - 2.0) * 4.0), 1.5, 8.5)
    UPDATE "Poem"
    SET "difficulty" = LEAST(8.5, GREATEST(1.5, ROUND((5.0 - ("easeFactor" - 2.0) * 4.0)::numeric, 2)::double precision));

    -- 3.2 按 status / pausedPrevStatus / stage / resumeStage / masteredCheckCount 确定性映射新列
    UPDATE "Poem"
    SET
      "subPhase" = CASE
        WHEN "status"::text = 'LEARNING'
          OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'LEARNING')
          THEN 'NONE'::"ActiveSubPhase"
        WHEN ("status"::text = 'REVIEWING' OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'REVIEWING'))
          AND "stage" <= 1
          THEN 'EARLY_1'::"ActiveSubPhase"
        WHEN ("status"::text = 'REVIEWING' OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'REVIEWING'))
          AND "stage" = 2
          THEN 'EARLY_2'::"ActiveSubPhase"
        WHEN "status"::text = 'RELEARNING'
          OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'RELEARNING')
          THEN 'RECOVER'::"ActiveSubPhase"
        ELSE 'NORMAL'::"ActiveSubPhase"
      END,
      "stability" = CASE
        WHEN "status"::text = 'LEARNING'
          OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'LEARNING')
          THEN 0.0
        WHEN "status"::text = 'RELEARNING'
          OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'RELEARNING')
          THEN 1.0
        WHEN "status"::text = 'MASTERED'
          OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'MASTERED')
          THEN CASE WHEN COALESCE("masteredCheckCount", 0) > 0 THEN 180.0 ELSE 110.0 END
        WHEN "stage" <= 1 THEN 1.0
        WHEN "stage" = 2 THEN 1.5
        WHEN "stage" = 3 THEN 3.0
        WHEN "stage" = 4 THEN 6.0
        WHEN "stage" = 5 THEN 11.0
        WHEN "stage" = 6 THEN 22.0
        WHEN "stage" = 7 THEN 45.0
        ELSE 70.0
      END,
      "recoveryTargetS" = CASE
        WHEN "status"::text = 'RELEARNING'
          OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'RELEARNING')
          THEN CASE "resumeStage"
            WHEN 4 THEN 5.0
            WHEN 5 THEN 8.0
            WHEN 6 THEN 15.0
            WHEN 9 THEN 30.0
            ELSE 6.0
          END
        ELSE NULL
      END,
      "graduatedAt" = CASE
        WHEN "status"::text = 'MASTERED'
          OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'MASTERED')
          OR (("status"::text = 'RELEARNING' OR ("status"::text = 'PAUSED' AND "pausedPrevStatus"::text = 'RELEARNING')) AND "resumeStage" = 9)
          THEN COALESCE("lastReviewedAt", "firstRecitedAt", "updatedAt")
        ELSE NULL
      END;

    -- 3.3 显式清洗 status 与 pausedPrevStatus（必须在删除旧枚举值前完成）
    UPDATE "Poem"
    SET "status" = 'ACTIVE'::"PoemStatus"
    WHERE "status"::text IN ('REVIEWING', 'RELEARNING', 'MASTERED');

    UPDATE "Poem"
    SET "pausedPrevStatus" = 'ACTIVE'::"PoemStatus"
    WHERE "pausedPrevStatus"::text IN ('REVIEWING', 'RELEARNING', 'MASTERED');
  END IF;
END $$;

-- 4. 重建 PoemStatus 枚举（仅保留 LEARNING, ACTIVE, PAUSED）
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM pg_enum e
    JOIN pg_type t ON e.enumtypid = t.oid
    WHERE t.typname = 'PoemStatus' AND e.enumlabel = 'REVIEWING'
  ) THEN
    ALTER TABLE "Poem" ALTER COLUMN "status" DROP DEFAULT;
    CREATE TYPE "PoemStatus_new" AS ENUM ('LEARNING', 'ACTIVE', 'PAUSED');
    ALTER TABLE "Poem"
      ALTER COLUMN "status" TYPE "PoemStatus_new" USING ("status"::text::"PoemStatus_new"),
      ALTER COLUMN "pausedPrevStatus" TYPE "PoemStatus_new" USING ("pausedPrevStatus"::text::"PoemStatus_new");
    DROP TYPE "PoemStatus";
    ALTER TYPE "PoemStatus_new" RENAME TO "PoemStatus";
    ALTER TABLE "Poem" ALTER COLUMN "status" SET DEFAULT 'LEARNING'::"PoemStatus";
  END IF;
END $$;

-- 5. 删除已废弃的旧列
ALTER TABLE "Poem"
  DROP COLUMN IF EXISTS "stage",
  DROP COLUMN IF EXISTS "easeFactor",
  DROP COLUMN IF EXISTS "masteredCheckCount",
  DROP COLUMN IF EXISTS "relearnSteps",
  DROP COLUMN IF EXISTS "relearnStepIndex",
  DROP COLUMN IF EXISTS "relearnFuzzyStreak",
  DROP COLUMN IF EXISTS "resumeStage";

ALTER TABLE "UserSetting"
  DROP COLUMN IF EXISTS "spotCheckFirstDays",
  DROP COLUMN IF EXISTS "spotCheckLaterDays";

COMMIT;

-- =============================================================================
-- 回滚说明：
--   若迁移或上线验证失败，请立即停止服务并通过 backup-postgres.sh 生成的备份恢复：
--   pg_restore -c -d "$DATABASE_URL" <backup_file.dump>
--   （或 psql "$DATABASE_URL" < <backup_file.sql>）
-- =============================================================================
