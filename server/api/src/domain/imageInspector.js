import { ValidationError } from './validators.js';

export const MAX_ILLUSTRATION_BYTES = 1_572_864; // 1.5 MB
export const MIN_ILLUSTRATION_WIDTH = 640;
export const MIN_ILLUSTRATION_HEIGHT = 360;
export const MAX_ILLUSTRATION_DIM = 4096;
export const MIN_LANDSCAPE_RATIO = 1.45;
export const MAX_LANDSCAPE_RATIO = 2.10;
const MAX_JPEG_SEGMENTS = 1024;

/**
 * 基于魔数识别图片真实格式（与原 profile.js 逐字节等价）。
 */
export function detectImageMime(buf) {
  if (!Buffer.isBuffer(buf) || buf.length < 12) return null;
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) {
    return 'image/jpeg';
  }
  if (
    buf[0] === 0x89 &&
    buf[1] === 0x50 &&
    buf[2] === 0x4e &&
    buf[3] === 0x47 &&
    buf[4] === 0x0d &&
    buf[5] === 0x0a &&
    buf[6] === 0x1a &&
    buf[7] === 0x0a
  ) {
    return 'image/png';
  }
  if (
    buf.subarray(0, 4).toString('ascii') === 'RIFF' &&
    buf.subarray(8, 12).toString('ascii') === 'WEBP'
  ) {
    return 'image/webp';
  }
  return null;
}

export function mimeToExtension(mimeType) {
  switch (mimeType) {
    case 'image/jpeg':
      return 'jpg';
    case 'image/png':
      return 'png';
    case 'image/webp':
      return 'webp';
    default:
      return null;
  }
}

function parsePngDimensions(buf) {
  if (buf.length < 24) return null;
  if (buf.subarray(12, 16).toString('ascii') !== 'IHDR') return null;
  const width = buf.readUInt32BE(16);
  const height = buf.readUInt32BE(20);
  if (width <= 0 || height <= 0) return null;
  return { width, height };
}

function isJpegSofMarker(marker) {
  return (
    (marker >= 0xc0 && marker <= 0xc3) ||
    (marker >= 0xc5 && marker <= 0xc7) ||
    (marker >= 0xc9 && marker <= 0xcb) ||
    (marker >= 0xcd && marker <= 0xcf)
  );
}

function parseJpegDimensions(buf) {
  if (buf.length < 4 || buf[0] !== 0xff || buf[1] !== 0xd8) return null;
  let offset = 2;
  let segments = 0;

  while (offset + 1 < buf.length && segments < MAX_JPEG_SEGMENTS) {
    segments += 1;
    // 查找 0xFF 标记前缀，限制连续填充字节跳过不越界
    while (offset < buf.length && buf[offset] !== 0xff) {
      offset += 1;
    }
    while (offset < buf.length && buf[offset] === 0xff) {
      offset += 1;
    }
    if (offset >= buf.length) return null;

    const marker = buf[offset];
    offset += 1;

    // 独立无长度标记：SOI / EOI / TEM / RST0..RST7
    if (marker === 0x00 || marker === 0x01 || (marker >= 0xd0 && marker <= 0xd9)) {
      if (marker === 0xd9 || marker === 0xda) return null; // EOI 或 SOS 仍未找到 SOF
      continue;
    }
    if (marker === 0xda) return null; // 到达扫描数据区

    if (offset + 2 > buf.length) return null;
    const segLen = buf.readUInt16BE(offset);
    if (segLen < 2 || offset + segLen > buf.length) return null;

    if (isJpegSofMarker(marker)) {
      if (segLen < 7 || offset + 7 > buf.length) return null;
      const height = buf.readUInt16BE(offset + 3);
      const width = buf.readUInt16BE(offset + 5);
      if (width <= 0 || height <= 0) return null;
      return { width, height };
    }

    offset += segLen;
  }

  return null;
}

function parseWebpDimensions(buf) {
  if (buf.length < 21) return null;
  const chunk = buf.subarray(12, 16).toString('ascii');

  if (chunk === 'VP8X') {
    if (buf.length < 30) return null;
    const width = 1 + (buf[24] | (buf[25] << 8) | (buf[26] << 16));
    const height = 1 + (buf[27] | (buf[28] << 8) | (buf[29] << 16));
    return width > 0 && height > 0 ? { width, height } : null;
  }

  if (chunk === 'VP8 ') {
    if (buf.length < 30) return null;
    // 关键帧起始码 0x9D 0x01 0x2A
    if (buf[23] !== 0x9d || buf[24] !== 0x01 || buf[25] !== 0x2a) return null;
    const width = buf.readUInt16LE(26) & 0x3fff;
    const height = buf.readUInt16LE(28) & 0x3fff;
    return width > 0 && height > 0 ? { width, height } : null;
  }

  if (chunk === 'VP8L') {
    if (buf.length < 25 || buf[20] !== 0x2f) return null;
    const b0 = buf[21];
    const b1 = buf[22];
    const b2 = buf[23];
    const b3 = buf[24];
    const bits = (b0 | (b1 << 8) | (b2 << 16) | (b3 << 24)) >>> 0;
    const width = (bits & 0x3fff) + 1;
    const height = ((bits >>> 14) & 0x3fff) + 1;
    return width > 0 && height > 0 ? { width, height } : null;
  }

  return null;
}

/**
 * 解析 PNG / JPEG / WebP 像素宽高（仅用于元数据与横屏校验，不作为解码权威）。
 */
export function parseImageDimensions(buf, mimeType) {
  if (!Buffer.isBuffer(buf)) return null;
  switch (mimeType) {
    case 'image/png':
      return parsePngDimensions(buf);
    case 'image/jpeg':
      return parseJpegDimensions(buf);
    case 'image/webp':
      return parseWebpDimensions(buf);
    default:
      return null;
  }
}

/**
 * 强校验绘本图片体积、真实魔数、分辨率及横屏比例。
 */
export function validateIllustrationImage(buf) {
  if (!Buffer.isBuffer(buf) || buf.length === 0) {
    throw new ValidationError(400, 'INVALID_IMAGE', '图片内容为空');
  }
  if (buf.length > MAX_ILLUSTRATION_BYTES) {
    throw new ValidationError(413, 'ILLUSTRATION_TOO_LARGE', '单张绘本图片不能超过 1.5 MB');
  }
  const mimeType = detectImageMime(buf);
  if (!mimeType) {
    throw new ValidationError(400, 'INVALID_IMAGE', '仅支持 JPG、PNG 或 WebP 图片');
  }
  const dims = parseImageDimensions(buf, mimeType);
  if (!dims) {
    throw new ValidationError(400, 'INVALID_IMAGE', '无法识别有效的图片分辨率信息');
  }
  const { width, height } = dims;
  if (
    width < MIN_ILLUSTRATION_WIDTH ||
    height < MIN_ILLUSTRATION_HEIGHT ||
    width > MAX_ILLUSTRATION_DIM ||
    height > MAX_ILLUSTRATION_DIM
  ) {
    throw new ValidationError(
      400,
      'INVALID_ASPECT_RATIO',
      `图片分辨率 ${width}x${height} 不在允许范围（${MIN_ILLUSTRATION_WIDTH}x${MIN_ILLUSTRATION_HEIGHT} ~ ${MAX_ILLUSTRATION_DIM}x${MAX_ILLUSTRATION_DIM}）`
    );
  }
  const ratio = width / height;
  if (width <= height || ratio < MIN_LANDSCAPE_RATIO || ratio > MAX_LANDSCAPE_RATIO) {
    throw new ValidationError(
      400,
      'INVALID_ASPECT_RATIO',
      `绘本图片须为横屏 16:9 比例（当前 ${width}x${height}，宽高比 ${ratio.toFixed(2)}）`
    );
  }
  return {
    mimeType,
    sizeBytes: buf.length,
    width,
    height,
  };
}
