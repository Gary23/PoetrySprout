import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { pinyin } from 'pinyin-pro';
import { PART1_POEMS } from './poems-part1-75.mjs';
import { PART2_POEMS } from './poems-part2-80.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(__dirname, '../../..');

// 小学课内 113 首精确集合（与《漫画小学必背诗词》/ 部编版 1-6 年级课本 113 首一一对应）
// 注：第一套 75 首全部在课内 113 首内，第二套 80 首中另含 38 首课内必背，合计精准 113 首！
const PART2_IN_TEXTBOOK_CODES = new Set([
  'DBJ-076', // 长歌行
  'DBJ-080', // 蝉
  'DBJ-082', // 风
  'DBJ-085', // 回乡偶书
  'DBJ-087', // 凉州词（王之涣）
  'DBJ-088', // 过故人庄
  'DBJ-090', // 采莲曲
  'DBJ-092', // 古朗月行（节选）
  'DBJ-093', // 赠汪伦
  'DBJ-094', // 早发白帝城
  'DBJ-095', // 独坐敬亭山
  'DBJ-096', // 黄鹤楼送孟浩然之广陵
  'DBJ-101', // 鹿柴
  'DBJ-102', // 鸟鸣涧
  'DBJ-105', // 别董大
  'DBJ-107', // 江畔独步寻花
  'DBJ-111', // 渔歌子
  'DBJ-112', // 滁州西涧
  'DBJ-113', // 游子吟
  'DBJ-116', // 悯农（其一）
  'DBJ-117', // 赋得古原草送别
  'DBJ-118', // 忆江南
  'DBJ-119', // 大林寺桃花
  'DBJ-121', // 江雪
  'DBJ-122', // 寻隐者不遇
  'DBJ-123', // 小儿垂钓
  'DBJ-128', // 嫦娥
  'DBJ-131', // 乞巧
  'DBJ-132', // 蜂
  'DBJ-136', // 梅花
  'DBJ-141', // 观书有感（其一）
  'DBJ-142', // 观书有感（其二）
  'DBJ-143', // 春日
  'DBJ-147', // 乡村四月
  'DBJ-150', // 画鸡
  'DBJ-151', // 舟夜书所见
  'DBJ-152', // 所见
  'DBJ-155', // 卜算子·咏梅
]);

// 古诗经典多音字人工校对覆盖表（按 词组/诗句片段 -> 对应汉字精准拼音，避免现代词库误判古诗读音）
const CLASSICAL_OVERRIDES = [
  ['曲项向天歌', { '曲': 'qū' }],
  ['天似穹庐，笼盖四野', { '笼': 'lǒng' }],
  ['风吹草低见牛羊', { '见': 'xiàn' }],
  ['草长莺飞二月天', { '长': 'zhǎng' }],
  ['一行白鹭上青天', { '行': 'háng' }],
  ['远上寒山石径斜', { '斜': 'xié' }],
  ['白云生处有人家', { '处': 'chù' }],
  ['停车坐爱枫林晚', { '坐': 'zuò' }],
  ['湖光秋月两相和', { '和': 'hé' }],
  ['不教胡马度阴山', { '教': 'jiào' }],
  ['单于夜遁逃', { '单': 'chán', '于': 'yú' }],
  ['欲将轻骑逐', { '将': 'jiāng', '骑': 'qí' }],
  ['最喜小儿亡赖', { '亡': 'wú' }],
  ['我劝天公重抖擞', { '重': 'chóng' }],
  ['风一更，雪一更', { '更': 'gēng' }],
  ['更上一层楼', { '更': 'gèng' }],
  ['稚子金盆脱晓冰', { '脱': 'tuō' }],
  ['彩丝穿取当银钲', { '当': 'dàng' }],
  ['忽作玻璃碎地声', { '作': 'zuò' }],
  ['山衔落日浸寒漪', { '浸': 'jìn' }],
  ['路转溪桥忽见', { '见': 'xiàn' }],
  ['九曲黄河万里沙', { '曲': 'qū' }],
  ['浪淘风簸自天涯', { '簸': 'bǒ' }],
  ['茅檐长扫净无苔', { '长': 'cháng' }],
  ['一水护田将绿绕', { '将': 'jiāng' }],
  ['雨雪霏霏', { '雨': 'yù' }],
  ['劝君更尽一杯酒', { '更': 'gèng' }],
  ['花重锦官城', { '重': 'zhòng' }],
  ['京口瓜洲一水间', { '间': 'jiàn' }],
  ['钟山只隔数重山', { '只': 'zhǐ', '数': 'shù', '重': 'chóng' }],
  ['牙璋辞凤阙', { '阙': 'què' }],
  ['城阙辅三秦', { '阙': 'què' }],
  ['宫阙万间都做了土', { '阙': 'què', '了': 'le' }],
  ['只在此山中', { '只': 'zhǐ' }],
  ['只留清气满乾坤', { '只': 'zhǐ' }],
  ['只缘身在此山中', { '只': 'zhǐ' }],
  ['只有敬亭山', { '只': 'zhǐ' }],
  ['万水千山只等闲', { '只': 'zhǐ' }],
  ['千磨万击还坚劲', { '还': 'hái' }],
  ['理还乱', { '还': 'hái' }],
  ['还来就菊花', { '还': 'hái' }],
  ['乡音无改鬓毛衰', { '衰': 'shuāi' }],
  ['万里长征人未还', { '还': 'huán' }],
  ['不破楼兰终不还', { '还': 'huán' }],
  ['溪头卧剥莲蓬', { '剥': 'bō', '蓬': 'péng' }],
  ['孤城遥望玉门关', { '遥': 'yáo' }],
  ['明月何时照我还', { '还': 'huán' }],
  ['谁道人生无再少', { '少': 'shào' }],
  ['朝露待日晞', { '朝': 'zhāo' }],
  ['焜黄华叶衰', { '华': 'huá', '衰': 'shuāi' }],
  ['少壮不努力', { '少': 'shào' }],
  ['带月荷锄归', { '荷': 'hè' }],
  ['道狭草木长', { '长': 'zhǎng' }],
  ['衣沾不足惜', { '沾': 'zhān' }],
  ['解落三秋叶', { '解': 'jiě' }],
  ['少小离家老大回', { '少': 'shào' }],
  ['乡音无改鬓毛衰', { '衰': 'shuāi' }],
  ['铁骑绕龙城', { '骑': 'qí' }],
  ['宁为百夫长', { '宁': 'nìng', '长': 'zhǎng' }],
  ['朝辞白帝彩云间', { '朝': 'zhāo' }],
  ['千里江陵一日还', { '还': 'huán' }],
  ['轻舟已过万重山', { '重': 'chóng' }],
  ['将登太行雪满山', { '行': 'háng' }],
  ['返景入深林', { '景': 'yǐng' }],
  ['单车欲问边', { '单': 'dān' }],
  ['属国过居延', { '属': 'shǔ' }],
  ['萧关逢候骑', { '骑': 'qí' }],
  ['都护在燕然', { '都': 'dū', '燕': 'yān' }],
  ['荡胸生曾云', { '曾': 'céng' }],
  ['浑欲不胜簪', { '胜': 'shēng' }],
  ['我言秋日胜春朝', { '朝': 'zhāo' }],
  ['几处早莺争暖树', { '处': 'chù' }],
  ['浅草才能没马蹄', { '没': 'mò' }],
  ['怕得鱼惊不应人', { '应': 'yìng' }],
  ['塞上燕脂凝夜紫', { '燕': 'yān' }],
  ['折戟沉沙铁未销', { '折': 'zhé' }],
  ['自将磨洗认前朝', { '将': 'jiāng', '朝': 'cháo' }],
  ['青鸟殷勤为探看', { '为': 'wèi', '看': 'kān' }],
  ['为谁辛苦为谁甜', { '为': 'wèi' }],
  ['塞下秋来风景异', { '塞': 'sài' }],
  ['燕然未勒归无计', { '燕': 'yān' }],
  ['一曲新词酒一杯', { '曲': 'qǔ' }],
  ['为有暗香来', { '为': 'wèi' }],
  ['千骑卷平冈', { '骑': 'qí' }],
  ['为报倾城随太守', { '为': 'wèi' }],
  ['问渠那得清如许', { '那': 'nǎ' }],
  ['为有源头活水来', { '为': 'wèi' }],
  ['才了蚕桑又插田', { '了': 'liǎo' }],
  ['醉里挑灯看剑', { '挑': 'tiǎo' }],
  ['八百里分麾下炙', { '炙': 'zhì' }],
  ['马作的卢飞快', { '的': 'dì' }],
  ['了却君王天下事', { '了': 'liǎo' }],
  ['燕山月似钩', { '燕': 'yān' }],
  ['千门万户曈曈日', { '曈': 'tóng' }],
  ['知有儿童挑促织', { '挑': 'tiǎo' }],
  ['春风送暖入屠苏', { '屠': 'tú' }],
  ['江畔独步寻花', { '畔': 'pàn' }],
  ['烟笼寒水月笼沙', { '笼': 'lóng' }],
  ['商女不知亡国恨', { '商': 'shāng' }],
  ['过零丁洋', { '零': 'líng' }],
  ['汗青', { '汗': 'hàn' }],
  ['脉脉不得语', { '脉': 'mò' }],
  ['长恨春归无觅处', { '处': 'chù' }],
  ['云深不知处', { '处': 'chù' }],
  ['蓬头稚子学垂纶', { '纶': 'lún' }],
  ['白发谁家翁媪', { '发': 'fà', '媪': 'ǎo' }],
  ['可怜白发生', { '发': 'fà' }],
  ['将军白发征夫泪', { '发': 'fà' }],
  ['白头搔更短', { '更': 'gèng' }],
  ['大渡桥横铁索寒', { '横': 'héng' }],
  ['乌蒙磅礴走泥丸', { '磅': 'páng', '礴': 'bó' }],
  ['五岭逶迤腾细浪', { '逶': 'wēi', '迤': 'yí' }],
  ['山岛竦峙', { '竦': 'sǒng', '峙': 'zhì' }],
  ['水何澹澹', { '澹': 'dàn' }],
  ['星汉灿烂', { '汉': 'hàn' }],
  ['垂緌饮清露', { '緌': 'ruí' }],
  ['非是藉秋风', { '藉': 'jiè' }],
  ['东皋薄暮望', { '薄': 'bó' }],
  ['徙倚欲何依', { '徙': 'xǐ', '倚': 'yǐ' }],
  ['玉盘珍羞直万钱', { '直': 'zhí' }],
  ['年少万兜鍪', { '少': 'shào', '兜': 'dōu', '鍪': 'móu' }],
  ['落红不是无情物', { '落': 'luò' }],
  ['月黑见渔灯', { '见': 'jiàn' }],
  ['散作满河星', { '散': 'sàn' }],
  ['走将来', { '将': 'jiāng' }],
  ['因风飞过蔷薇', { '蔷': 'qiáng', '薇': 'wēi' }],
  ['却看妻子愁何在', { '看': 'kàn' }],
  ['漫卷诗书喜欲狂', { '卷': 'juǎn' }],
  ['荷尽已无擎雨盖', { '荷': 'hé', '擎': 'qíng' }],
  ['梅雪争春未肯降', { '降': 'xiáng' }],
  ['骚人阁笔费评章', { '阁': 'gé' }],
  ['童孙未解供耕织', { '供': 'gòng' }],
  ['也傍桑阴学种瓜', { '傍': 'bàng', '种': 'zhòng' }],
  ['山色空蒙雨亦奇', { '蒙': 'méng' }],
  ['水光潋滟晴方好', { '潋': 'liàn', '滟': 'yàn' }],
  ['蒌蒿满地芦芽短', { '蒌': 'lóu', '蒿': 'hāo' }],
  ['草满池塘水满陂', { '陂': 'bēi' }],
  ['短笛无腔信口吹', { '腔': 'qiāng' }],
  ['孤帆远影碧空尽', { '尽': 'jìn' }],
  ['应怜屐齿印苍苔', { '应': 'yīng', '屐': 'jī' }],
  ['纤纤擢素手', { '纤': 'xiān', '擢': 'zhuó' }],
  ['札札弄机杼', { '札': 'zhá', '杼': 'zhù' }],
  ['泣涕零如雨', { '涕': 'tì' }],
  ['槲叶落山路', { '槲': 'hú' }],
  ['枳花明驿墙', { '枳': 'zhǐ' }],
  ['凫雁满回塘', { '凫': 'fú' }],
  ['身向榆关那畔行', { '那': 'nà' }],
  ['聒碎乡心梦不成', { '聒': 'guō' }],
  ['数重山', { '数': 'shù', '重': 'chóng' }],
  ['一水间', { '间': 'jiàn' }],
  ['花落知多少', { '少': 'shǎo' }],
  ['处处闻啼鸟', { '处': 'chù' }],
  ['春眠不觉晓', { '觉': 'jué' }],
];

const PUNCT_RE = /[，。！？、；：“”‘’（）《》·\s]/;

function annotateLine(line) {
  const chars = Array.from(line);
  // 使用 pinyin-pro 按整句分词注音
  const rawArr = pinyin(line, { type: 'array', nonZh: 'consecutive' });

  // 逐字符精确对齐（pinyin-pro 对连续非中文可能合并，因此逐字安全对齐）
  const result = [];
  let rawPtr = 0;
  // 为了 100% 字符对齐，先通过 pinyin-pro 的非合并逐字数组（用 segment 保持词组多音字上下文）
  const zhOnly = chars.filter((c) => !PUNCT_RE.test(c)).join('');
  const zhPinyins = pinyin(zhOnly, { type: 'array' });
  let zhIdx = 0;
  for (const ch of chars) {
    if (PUNCT_RE.test(ch)) {
      result.push('');
    } else {
      result.push(zhPinyins[zhIdx++] || '');
    }
  }

  // 应用古诗多音字人工校对表
  for (const [phrase, map] of CLASSICAL_OVERRIDES) {
    let start = line.indexOf(phrase);
    while (start !== -1) {
      const pChars = Array.from(phrase);
      const linePrefixLen = Array.from(line.slice(0, start)).length;
      for (let i = 0; i < pChars.length; i++) {
        const c = pChars[i];
        if (map[c]) {
          result[linePrefixLen + i] = map[c];
        }
      }
      start = line.indexOf(phrase, start + 1);
    }
  }

  // 校验长度严格一致
  if (result.length !== chars.length) {
    throw new Error(`拼音对齐长度不一致: "${line}" (${result.length} != ${chars.length})`);
  }
  return result;
}

const allRaw = [
  ...PART1_POEMS.map((p, idx) => ({ ...p, order: idx + 1, part: '必背75首', inTextbook113: true })),
  ...PART2_POEMS.map((p, idx) => ({
    ...p,
    order: 75 + idx + 1,
    part: '拓展80首',
    inTextbook113: PART2_IN_TEXTBOOK_CODES.has(p.code),
  })),
];

const finalPoems = allRaw.map((p) => {
  const pinyinLines = p.lines.map(annotateLine);
  const tags = Array.from(new Set([
    ...p.tags,
    ...(p.inTextbook113 ? ['课内113首'] : []),
  ]));
  return {
    presetCode: p.code,
    order: p.order,
    part: p.part,
    inTextbook113: p.inTextbook113,
    title: p.title,
    dynasty: p.dynasty,
    author: p.author,
    contentLines: p.lines,
    pinyinLines,
    translation: p.translation,
    tags,
  };
});

// 严格校验
const part1Count = finalPoems.filter((p) => p.part === '必背75首').length;
const part2Count = finalPoems.filter((p) => p.part === '拓展80首').length;
const textbookCount = finalPoems.filter((p) => p.inTextbook113).length;
const codeSet = new Set(finalPoems.map((p) => p.presetCode));

if (finalPoems.length !== 155 || part1Count !== 75 || part2Count !== 80) {
  throw new Error(`篇目总数异常: total=${finalPoems.length}, p1=${part1Count}, p2=${part2Count}`);
}
if (textbookCount !== 113) {
  throw new Error(`课内 113 首计数异常: ${textbookCount}`);
}
if (codeSet.size !== 155) {
  throw new Error(`presetCode 存在重复: ${codeSet.size}`);
}

for (const p of finalPoems) {
  p.contentLines.forEach((line, li) => {
    const chars = Array.from(line);
    const pys = p.pinyinLines[li];
    chars.forEach((ch, ci) => {
      if (!PUNCT_RE.test(ch) && !pys[ci]) {
        throw new Error(`缺少拼音: ${p.presetCode} ${p.title} "${ch}" in "${line}"`);
      }
    });
  });
}

const payload = {
  catalog: '斗半匠《小学生必背古诗词 75+80 首》（100% 覆盖小学课本 113 首）',
  version: '1.0.0',
  total: finalPoems.length,
  part1Count,
  part2Count,
  textbook113Count: textbookCount,
  poems: finalPoems,
};

const jsonStr = JSON.stringify(payload, null, 2);

const targets = [
  path.join(ROOT, 'data/poems-dbj-75-80.json'),
  path.join(ROOT, 'server/api/src/data/poems-dbj-75-80.json'),
  path.join(ROOT, 'android/app/src/main/assets/poems-dbj-75-80.json'),
];

for (const target of targets) {
  fs.mkdirSync(path.dirname(target), { recursive: true });
  fs.writeFileSync(target, jsonStr, 'utf8');
}

console.log(`✅ 成功生成 155 首预置词库 JSON (必背75首=${part1Count}, 拓展80首=${part2Count}, 课内113首=${textbookCount})`);
console.log(`   输出路径:\n   - ${targets.join('\n   - ')}`);
