import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { validateIllustrationImage } from '../src/domain/imageInspector.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PRESET_FILE = path.join(__dirname, '../src/data/poems-dbj-75-80.json');
const DIR_CODE_RE = /^[A-Z0-9_-]{1,32}$/;
const FRAME_FILE_RE = /^(\d{2})(?:[_-].+)?\.(jpe?g|png|webp)$/i;
const IGNORED_NAMES = new Set(['.DS_Store', 'Thumbs.db', '.gitkeep']);

export function sha256Hex(buf) {
  return crypto.createHash('sha256').update(buf).digest('hex');
}

/**
 * 扫描本地绘本目录并执行前置完整性与图片合规校验。
 */
export async function scanIllustrationDirectory(rootDir, catalogPoems, { onlyPoemCode = null } = {}) {
  const catalogMap = new Map(catalogPoems.map((p) => [p.presetCode, p]));
  const rootAbs = path.resolve(rootDir);
  const entries = await fs.readdir(rootAbs, { withFileTypes: true });
  const results = [];

  const targetDirs = entries
    .filter((e) => e.isDirectory() && DIR_CODE_RE.test(e.name))
    .map((e) => e.name)
    .filter((code) => !onlyPoemCode || code === onlyPoemCode)
    .sort();

  for (const presetCode of targetDirs) {
    const preset = catalogMap.get(presetCode);
    if (!preset) {
      results.push({
        presetCode,
        valid: false,
        error: `词库中不存在预置编码 ${presetCode}`,
        frames: [],
      });
      continue;
    }

    const poemDir = path.join(rootAbs, presetCode);
    const files = (await fs.readdir(poemDir, { withFileTypes: true }))
      .filter((f) => f.isFile() && !IGNORED_NAMES.has(f.name) && !f.name.startsWith('.'));

    const parsed = [];
    let fileError = null;

    for (const file of files) {
      const m = FRAME_FILE_RE.exec(file.name);
      if (!m) {
        fileError = `文件命名不符合 01_xxx.(jpg|png|webp) 规范: ${file.name}`;
        break;
      }
      const oneBasedIdx = Number(m[1]);
      if (!Number.isInteger(oneBasedIdx) || oneBasedIdx < 1) {
        fileError = `非法分镜序号: ${file.name}`;
        break;
      }
      parsed.push({
        sceneIndex: oneBasedIdx - 1,
        lineIndex: oneBasedIdx - 1,
        fileName: file.name,
        absPath: path.join(poemDir, file.name),
      });
    }

    if (fileError) {
      results.push({ presetCode, title: preset.title, valid: false, error: fileError, frames: [] });
      continue;
    }

    parsed.sort((a, b) => a.sceneIndex - b.sceneIndex);
    const expectedCount = preset.contentLines.length;
    if (parsed.length !== expectedCount) {
      results.push({
        presetCode,
        title: preset.title,
        valid: false,
        error: `《${preset.title}》共 ${expectedCount} 句，但本地目录共有 ${parsed.length} 张图`,
        frames: [],
      });
      continue;
    }

    for (let i = 0; i < parsed.length; i += 1) {
      if (parsed[i].sceneIndex !== i) {
        fileError = `分镜序号不连续或重复：期望第 ${String(i + 1).padStart(2, '0')} 帧，实际为 ${parsed[i].fileName}`;
        break;
      }
    }
    if (fileError) {
      results.push({ presetCode, title: preset.title, valid: false, error: fileError, frames: [] });
      continue;
    }

    const frames = [];
    for (const item of parsed) {
      try {
        const buf = await fs.readFile(item.absPath);
        const inspected = validateIllustrationImage(buf);
        frames.push({
          ...item,
          sha256: sha256Hex(buf),
          mimeType: inspected.mimeType,
          sizeBytes: inspected.sizeBytes,
          width: inspected.width,
          height: inspected.height,
          buffer: buf,
        });
      } catch (err) {
        fileError = `${item.fileName}: ${err.message}`;
        break;
      }
    }

    if (fileError) {
      results.push({ presetCode, title: preset.title, valid: false, error: fileError, frames: [] });
      continue;
    }

    results.push({
      presetCode,
      title: preset.title,
      valid: true,
      error: null,
      frames,
    });
  }

  return results;
}

/**
 * 对比本地分镜与云端现状，计算需上传的增量 Blob 与是否需要重新发布。
 */
export function computeIncrementalPlan(localFrames, remoteSet) {
  const remoteMap = new Map(
    (remoteSet?.frames || []).map((f) => [f.sceneIndex, String(f.sha256 || '').toLowerCase()])
  );
  const unchanged =
    Boolean(remoteSet?.exists) &&
    remoteMap.size === localFrames.length &&
    localFrames.every((f) => remoteMap.get(f.sceneIndex) === f.sha256);

  if (unchanged) {
    return { needsPublish: false, blobsToUpload: [] };
  }

  const remoteShas = new Set(remoteMap.values());
  const seenLocalShas = new Set();
  const blobsToUpload = [];
  for (const frame of localFrames) {
    if (!remoteShas.has(frame.sha256) && !seenLocalShas.has(frame.sha256)) {
      seenLocalShas.add(frame.sha256);
      blobsToUpload.push(frame);
    }
  }
  return { needsPublish: true, blobsToUpload };
}

function parseArgs(argv) {
  const opts = {
    dir: null,
    poem: null,
    dryRun: false,
    concurrency: 3,
    retries: 2,
    styleTag: 'ink-watercolor-v1',
  };
  for (let i = 0; i < argv.length; i += 1) {
    const a = argv[i];
    if (a === '--dir' && argv[i + 1]) {
      opts.dir = argv[++i];
    } else if (a === '--poem' && argv[i + 1]) {
      opts.poem = argv[++i];
    } else if (a === '--style' && argv[i + 1]) {
      opts.styleTag = argv[++i];
    } else if (a === '--concurrency' && argv[i + 1]) {
      opts.concurrency = Math.max(1, Math.min(8, Number(argv[++i]) || 3));
    } else if (a === '--retries' && argv[i + 1]) {
      opts.retries = Math.max(0, Math.min(5, Number(argv[++i]) || 2));
    } else if (a === '--dry-run') {
      opts.dryRun = true;
    }
  }
  return opts;
}

async function fetchWithRetry(url, init, retries) {
  const backoff = [500, 1500, 3000, 5000, 8000];
  let lastErr;
  for (let attempt = 0; attempt <= retries; attempt += 1) {
    try {
      const res = await fetch(url, init);
      if (res.status >= 500 && attempt < retries) {
        await new Promise((r) => setTimeout(r, backoff[attempt] || 1500));
        continue;
      }
      return res;
    } catch (err) {
      lastErr = err;
      if (attempt < retries) {
        await new Promise((r) => setTimeout(r, backoff[attempt] || 1500));
        continue;
      }
    }
  }
  throw lastErr;
}

async function runPool(items, concurrency, worker) {
  let idx = 0;
  const runners = Array.from({ length: Math.min(concurrency, items.length) }, async () => {
    while (idx < items.length) {
      const current = items[idx++];
      await worker(current);
    }
  });
  await Promise.all(runners);
}

async function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (!opts.dir) {
    console.error('用法: node scripts/upload-illustrations.mjs --dir <目录> [--poem DBJ-001] [--dry-run] [--concurrency 3] [--retries 2]');
    process.exit(1);
  }

  const serverUrl = (process.env.POETRY_SERVER_URL || 'http://47.105.114.38/poetry').replace(/\/+$/, '');
  const adminToken = String(process.env.ILLUSTRATION_ADMIN_TOKEN || '').trim();
  if (!opts.dryRun && !adminToken) {
    console.error('缺少环境变量 ILLUSTRATION_ADMIN_TOKEN（若仅需本地预检可加 --dry-run）');
    process.exit(1);
  }

  const catalog = JSON.parse(await fs.readFile(PRESET_FILE, 'utf8'));
  const scanned = await scanIllustrationDirectory(opts.dir, catalog.poems, {
    onlyPoemCode: opts.poem,
  });

  if (scanned.length === 0) {
    console.error(`在目录 ${opts.dir} 中未找到匹配 ${opts.poem || 'DBJ-xxx'} 的古诗子目录`);
    process.exit(1);
  }

  let hasFailure = false;
  for (const poemEntry of scanned) {
    const t0 = Date.now();
    if (!poemEntry.valid) {
      hasFailure = true;
      console.log(`[FAILED]    ${poemEntry.presetCode} ${poemEntry.title || ''} - ${poemEntry.error}`);
      continue;
    }

    if (opts.dryRun) {
      const totalKb = Math.round(poemEntry.frames.reduce((s, f) => s + f.sizeBytes, 0) / 1024);
      console.log(`[DRY-RUN]   ${poemEntry.presetCode} 《${poemEntry.title}》 (${poemEntry.frames.length} 帧, ${totalKb} KB) 本地校验通过`);
      continue;
    }

    try {
      const statusRes = await fetchWithRetry(
        `${serverUrl}/api/v1/admin/illustrations/${poemEntry.presetCode}`,
        { headers: { 'X-Admin-Token': adminToken } },
        opts.retries
      );
      if (!statusRes.ok) {
        const body = await statusRes.text();
        throw new Error(`查询云端状态失败 HTTP ${statusRes.status}: ${body}`);
      }
      const remoteSet = await statusRes.json();
      const plan = computeIncrementalPlan(poemEntry.frames, remoteSet);

      if (!plan.needsPublish) {
        console.log(`[SKIPPED]   ${poemEntry.presetCode} 《${poemEntry.title}》 (${poemEntry.frames.length} 帧, unchanged, ${Date.now() - t0}ms)`);
        continue;
      }

      let uploadedBytes = 0;
      await runPool(plan.blobsToUpload, opts.concurrency, async (frame) => {
        const blobRes = await fetchWithRetry(
          `${serverUrl}/api/v1/admin/illustrations/blobs/${frame.sha256}`,
          {
            method: 'PUT',
            headers: {
              'X-Admin-Token': adminToken,
              'Content-Type': frame.mimeType,
            },
            body: frame.buffer,
          },
          opts.retries
        );
        if (!blobRes.ok) {
          const body = await blobRes.text();
          throw new Error(`上传 ${frame.fileName} 失败 HTTP ${blobRes.status}: ${body}`);
        }
        uploadedBytes += frame.sizeBytes;
      });

      const publishRes = await fetchWithRetry(
        `${serverUrl}/api/v1/admin/illustrations/${poemEntry.presetCode}`,
        {
          method: 'PUT',
          headers: {
            'X-Admin-Token': adminToken,
            'Content-Type': 'application/json',
          },
          body: JSON.stringify({
            styleTag: opts.styleTag,
            frames: poemEntry.frames.map((f) => ({
              sceneIndex: f.sceneIndex,
              lineIndex: f.lineIndex,
              sha256: f.sha256,
            })),
          }),
        },
        opts.retries
      );
      if (!publishRes.ok) {
        const body = await publishRes.text();
        throw new Error(`发布整诗失败 HTTP ${publishRes.status}: ${body}`);
      }
      const pubJson = await publishRes.json();
      const tag = remoteSet.exists ? 'UPDATED' : 'PUBLISHED';
      console.log(
        `[${tag}] ${poemEntry.presetCode} 《${poemEntry.title}》 v${pubJson.manifestVersion} (${poemEntry.frames.length} 帧, 上传 ${Math.round(uploadedBytes / 1024)} KB, ${Date.now() - t0}ms)`
      );
    } catch (err) {
      hasFailure = true;
      console.log(`[FAILED]    ${poemEntry.presetCode} 《${poemEntry.title}》 - ${err.message}`);
    }
  }

  process.exit(hasFailure ? 1 : 0);
}

const isMain = import.meta.url === `file://${process.argv[1]}`;
if (isMain) {
  await main();
}
