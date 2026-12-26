import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { mimeToExtension } from './imageInspector.js';

const SHA256_RE = /^[a-f0-9]{64}$/;
export const DEFAULT_ORPHAN_GRACE_MS = 3_600_000;

export function getIllustrationsStorageRoot(overrideDir) {
  const raw = overrideDir || process.env.ILLUSTRATIONS_STORAGE_DIR || '/app/data/illustrations';
  return path.resolve(raw);
}

/**
 * 基于 sha256 与 MIME 构建两级散列相对路径，确保不含有任何路径穿越字符。
 */
export function buildBlobStoragePath(sha256, mimeType) {
  const normalized = String(sha256 || '').toLowerCase();
  if (!SHA256_RE.test(normalized)) {
    throw new Error(`Invalid sha256: ${sha256}`);
  }
  const ext = mimeToExtension(mimeType);
  if (!ext) {
    throw new Error(`Unsupported mimeType: ${mimeType}`);
  }
  return `blobs/${normalized.slice(0, 2)}/${normalized}.${ext}`;
}

/**
 * 将相对存储路径解析为受 storageRoot 边界保护的绝对路径。
 */
export function resolveSafeBlobPath(storageRoot, storagePath) {
  if (!storagePath || typeof storagePath !== 'string') return null;
  if (path.isAbsolute(storagePath)) return null;
  const rootAbs = path.resolve(storageRoot);
  const resolved = path.resolve(rootAbs, storagePath);
  if (!resolved.startsWith(rootAbs + path.sep)) return null;
  return resolved;
}

export async function fileExistsReadable(absPath) {
  if (!absPath) return false;
  try {
    const stat = await fs.stat(absPath);
    return stat.isFile() && stat.size > 0;
  } catch {
    return false;
  }
}

/**
 * 原子写入 Blob 文件：同目录临时文件写盘后再 rename，避免半成品残损。
 */
export async function writeBlobAtomically(storageRoot, storagePath, buffer) {
  const absPath = resolveSafeBlobPath(storageRoot, storagePath);
  if (!absPath) {
    throw new Error(`Unsafe blob storagePath: ${storagePath}`);
  }
  await fs.mkdir(path.dirname(absPath), { recursive: true });
  const tmpPath = `${absPath}.tmp.${crypto.randomUUID()}`;
  try {
    await fs.writeFile(tmpPath, buffer);
    await fs.rename(tmpPath, absPath);
  } catch (err) {
    await fs.rm(tmpPath, { force: true }).catch(() => {});
    throw err;
  }
  return absPath;
}

/**
 * 清理超出宽限期且不再被任何 PoemIllustrationFrame 引用的孤儿 Blob。
 */
export async function cleanupOrphanBlobs(prisma, storageRoot, graceMs = DEFAULT_ORPHAN_GRACE_MS) {
  if (!prisma?.illustrationBlob?.findMany || !prisma?.illustrationBlob?.delete) {
    return { deletedCount: 0 };
  }
  const cutoff = new Date(Date.now() - Math.max(0, graceMs));
  const candidates = await prisma.illustrationBlob.findMany({
    where: {
      frames: { none: {} },
      createdAt: { lt: cutoff },
    },
    select: {
      sha256: true,
      storagePath: true,
    },
    take: 100,
  });

  let deletedCount = 0;
  for (const item of candidates) {
    try {
      await prisma.illustrationBlob.delete({ where: { sha256: item.sha256 } });
    } catch {
      // 若宽限期内刚被新事务引用（onDelete: Restrict），安全跳过
      continue;
    }
    const absPath = resolveSafeBlobPath(storageRoot, item.storagePath);
    if (absPath) {
      await fs.rm(absPath, { force: true }).catch(() => {});
    }
    deletedCount += 1;
  }
  return { deletedCount };
}
