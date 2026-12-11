import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PRESET_FILE = path.join(__dirname, '../data/poems-dbj-75-80.json');

let cachedCatalog = null;
export function getPresetCatalog() {
  if (!cachedCatalog) {
    cachedCatalog = JSON.parse(fs.readFileSync(PRESET_FILE, 'utf8'));
  }
  return cachedCatalog;
}

export async function presetRoutes(app) {
  // 查询 斗半匠 75+80（155首）预置词库，支持按 part / textbook113 / 关键词筛选
  app.get('/api/v1/presets', { preHandler: [app.authenticate] }, async (request) => {
    const { part, textbook113, q } = request.query || {};
    const catalog = getPresetCatalog();
    let list = catalog.poems;

    if (part) list = list.filter((p) => p.part === part);
    if (textbook113 === 'true') list = list.filter((p) => p.inTextbook113);
    if (q) {
      const kw = String(q).trim().toLowerCase();
      list = list.filter(
        (p) =>
          p.title.toLowerCase().includes(kw) ||
          p.author.toLowerCase().includes(kw) ||
          p.contentLines.join('').toLowerCase().includes(kw)
      );
    }

    return {
      catalog: catalog.catalog,
      total: list.length,
      poems: list,
    };
  });

  // 一键将预置词库中的某首诗导入到孩子学习计划（默认进入 LEARNING 初学态）
  app.post('/api/v1/presets/:presetCode/import', { preHandler: [app.authenticate] }, async (request, reply) => {
    const { presetCode } = request.params;
    const { profileId } = request.body || {};

    const profile = await app.prisma.childProfile.findFirst({
      where: { userId: request.user.sub, ...(profileId ? { id: profileId } : {}) },
    });
    if (!profile) {
      return reply.code(404).send({ error: 'PROFILE_NOT_FOUND', message: '未找到学习者档案' });
    }

    const preset = getPresetCatalog().poems.find((p) => p.presetCode === presetCode);
    if (!preset) {
      return reply.code(404).send({ error: 'PRESET_NOT_FOUND', message: '未找到对应词库古诗' });
    }

    const existing = await app.prisma.poem.findUnique({
      where: { profileId_presetCode: { profileId: profile.id, presetCode } },
    });
    if (existing && !existing.deletedAt) {
      return reply.code(200).send({ imported: false, poem: existing });
    }

    if (existing && existing.deletedAt) {
      const restored = await app.prisma.poem.update({
        where: { id: existing.id },
        data: { deletedAt: null, version: { increment: 1 } },
      });
      return reply.code(200).send({ imported: true, poem: restored });
    }

    const poem = await app.prisma.poem.create({
      data: {
        profileId: profile.id,
        presetCode: preset.presetCode,
        title: preset.title,
        dynasty: preset.dynasty,
        author: preset.author,
        contentLines: preset.contentLines,
        pinyinLines: preset.pinyinLines,
        translation: preset.translation,
        tags: preset.tags,
        status: 'LEARNING',
      },
    });
    return reply.code(201).send({ imported: true, poem });
  });
}
