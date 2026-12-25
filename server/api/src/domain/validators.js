export class ValidationError extends Error {
  constructor(statusCode, error, message) {
    super(message);
    this.name = 'ValidationError';
    this.statusCode = statusCode;
    this.error = error;
  }
}

export const NICKNAME_MAX_CODE_POINTS = 16;
const CLIENT_CLOCK_SKEW_CAP_MS = 60_000;

/**
 * 钳位客户端上报时间戳，避免异常超前设备时钟永久锁死服务端写入权。
 */
export function clampClientTimestamp(isoStrOrMs, nowMs = Date.now()) {
  let parsed = NaN;
  if (typeof isoStrOrMs === 'number') {
    parsed = isoStrOrMs;
  } else if (typeof isoStrOrMs === 'string' && isoStrOrMs.trim().length > 0) {
    parsed = Date.parse(isoStrOrMs);
  }
  if (!Number.isFinite(parsed) || parsed <= 0) {
    return nowMs;
  }
  return Math.min(parsed, nowMs + CLIENT_CLOCK_SKEW_CAP_MS);
}

/**
 * 版本优先 + 钳位时间戳 LWW 冲突判定。
 */
export function shouldAcceptClientMutation({
  serverExists,
  serverRevision,
  serverCompareMs,
  baseRevision,
  clientUpdatedAtMs,
}) {
  if (!serverExists) return true;
  if (Number.isInteger(baseRevision) && baseRevision >= 0 && serverRevision <= baseRevision) {
    return true;
  }
  return clientUpdatedAtMs >= (serverCompareMs ?? 0);
}

/**
 * 清洗并校验孩子昵称（剔除全部 ASCII 控制字符含 NUL，限制 1..16 Unicode 码点）。
 */
export function normalizeNickname(raw) {
  if (typeof raw !== 'string') {
    throw new ValidationError(400, 'INVALID_NICKNAME', '请输入有效的孩子名称');
  }
  const cleaned = raw.replace(/[\x00-\x1F\x7F]+/g, '').trim();
  if (!cleaned) {
    throw new ValidationError(400, 'INVALID_NICKNAME', '孩子名称不能为空');
  }
  const codePointLen = Array.from(cleaned).length;
  if (codePointLen > NICKNAME_MAX_CODE_POINTS) {
    throw new ValidationError(
      400,
      'INVALID_NICKNAME',
      `孩子名称最多 ${NICKNAME_MAX_CODE_POINTS} 个字`
    );
  }
  return cleaned;
}

function assertFiniteNumber(val, fieldName) {
  if (typeof val !== 'number' || !Number.isFinite(val)) {
    throw new ValidationError(400, 'INVALID_SETTINGS', `${fieldName} 必须为有效数值`);
  }
  return val;
}

/**
 * 校验家长算法与显示设置载荷（由 PATCH /api/v1/settings 与 POST /api/v1/sync/push 共同复用）。
 */
export function sanitizeSettingsPayload(body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    throw new ValidationError(400, 'INVALID_SETTINGS', '设置参数格式无效');
  }
  const data = {};

  if (body.dailyReviewCap !== undefined) {
    const v = Math.round(assertFiniteNumber(body.dailyReviewCap, 'dailyReviewCap'));
    if (v < 3 || v > 15) {
      throw new ValidationError(400, 'INVALID_SETTINGS', 'dailyReviewCap 必须在 3 到 15 之间');
    }
    data.dailyReviewCap = v;
  }

  if (body.dayCutoffHour !== undefined) {
    const v = Math.round(assertFiniteNumber(body.dayCutoffHour, 'dayCutoffHour'));
    if (v < 0 || v > 6) {
      throw new ValidationError(400, 'INVALID_SETTINGS', 'dayCutoffHour 必须在 0 到 6 之间');
    }
    data.dayCutoffHour = v;
  }

  if (body.targetRetention !== undefined) {
    const tr = Number(body.targetRetention);
    if (!Number.isFinite(tr)) {
      throw new ValidationError(
        400,
        'INVALID_TARGET_RETENTION',
        'targetRetention 仅支持 0.90（轻松模式）或 0.93（稳固模式）'
      );
    }
    if (Math.abs(tr - 0.9) < 1e-6) {
      data.targetRetention = 0.9;
    } else if (Math.abs(tr - 0.93) < 1e-6) {
      data.targetRetention = 0.93;
    } else {
      throw new ValidationError(
        400,
        'INVALID_TARGET_RETENTION',
        'targetRetention 仅支持 0.90（轻松模式）或 0.93（稳固模式）'
      );
    }
  }

  if (body.maxIntervalDays !== undefined) {
    const v = Math.round(assertFiniteNumber(body.maxIntervalDays, 'maxIntervalDays'));
    if (v < 60 || v > 365) {
      throw new ValidationError(400, 'INVALID_SETTINGS', 'maxIntervalDays 必须在 60 到 365 之间');
    }
    data.maxIntervalDays = v;
  }

  if (body.showPinyinByDefault !== undefined) {
    if (typeof body.showPinyinByDefault !== 'boolean') {
      throw new ValidationError(400, 'INVALID_SETTINGS', 'showPinyinByDefault 必须为布尔值');
    }
    data.showPinyinByDefault = body.showPinyinByDefault;
  }

  if (body.parentLockEnabled !== undefined) {
    if (typeof body.parentLockEnabled !== 'boolean') {
      throw new ValidationError(400, 'INVALID_SETTINGS', 'parentLockEnabled 必须为布尔值');
    }
    data.parentLockEnabled = body.parentLockEnabled;
  }

  if (body.ttsSpeed !== undefined) {
    const v = assertFiniteNumber(body.ttsSpeed, 'ttsSpeed');
    if (v < 0.5 || v > 1.3) {
      throw new ValidationError(400, 'INVALID_SETTINGS', 'ttsSpeed 必须在 0.5 到 1.3 之间');
    }
    data.ttsSpeed = Number(v.toFixed(2));
  }

  return data;
}
