import { crc32, deflateSync, inflateSync } from "node:zlib";

const SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
const RGB_TYPE = 2;
const PALETTE_TYPE = 3;
const BITS = 8;

export interface Picture {
  width: number;
  height: number;
  rgb: Buffer;
}

export function encodePng({ width, height, rgb }: Picture): Buffer {
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header.set([BITS, RGB_TYPE], 8);
  const lines = Buffer.alloc(height * (width * 3 + 1));
  for (let y = 0; y < height; y++) rgb.copy(lines, y * (width * 3 + 1) + 1, y * width * 3, (y + 1) * width * 3);
  return Buffer.concat([SIGNATURE, buildChunk("IHDR", header), buildChunk("IDAT", deflateSync(lines)), buildChunk("IEND", Buffer.alloc(0))]);
}

export function decodePng(file: Buffer): Picture {
  const chunks = readChunks(file);
  const header = chunks.find(({ type }) => type === "IHDR")!.data;
  const [width, height] = [header.readUInt32BE(0), header.readUInt32BE(4)];
  if (header[8] !== BITS || header[9] !== PALETTE_TYPE) throw new Error("The tiles must be an 8-bit palette PNG");
  const palette = chunks.find(({ type }) => type === "PLTE")!.data;
  const indexes = unfilter(inflateSync(Buffer.concat(chunks.filter(({ type }) => type === "IDAT").map(({ data }) => data))), width, height);
  const rgb = Buffer.alloc(width * height * 3);
  for (const [at, index] of indexes.entries()) palette.copy(rgb, at * 3, index * 3, index * 3 + 3);
  return { width, height, rgb };
}

function unfilter(lines: Buffer, width: number, height: number): Buffer {
  const pixels = Buffer.alloc(width * height);
  for (let y = 0; y < height; y++) for (let x = 0; x < width; x++) {
    const left = x === 0 ? 0 : pixels[y * width + x - 1];
    const up = y === 0 ? 0 : pixels[(y - 1) * width + x];
    const corner = x === 0 || y === 0 ? 0 : pixels[(y - 1) * width + x - 1];
    pixels[y * width + x] = lines[y * (width + 1) + x + 1] + predict(lines[y * (width + 1)], left, up, corner);
  }
  return pixels;
}

function predict(filter: number, left: number, up: number, corner: number): number {
  switch (filter) {
    case 0: return 0;
    case 1: return left;
    case 2: return up;
    case 3: return Math.floor((left + up) / 2);
    default: {
      const [byLeft, byUp, byCorner] = [Math.abs(up - corner), Math.abs(left - corner), Math.abs(left + up - 2 * corner)];
      return byLeft <= byUp && byLeft <= byCorner ? left : byUp <= byCorner ? up : corner;
    }
  }
}

function readChunks(file: Buffer): { type: string; data: Buffer }[] {
  const chunks = [];
  for (let at = SIGNATURE.length; at < file.length;) {
    const length = file.readUInt32BE(at);
    chunks.push({ type: file.toString("latin1", at + 4, at + 8), data: file.subarray(at + 8, at + 8 + length) });
    at += length + 12;
  }
  return chunks;
}

function buildChunk(type: string, data: Buffer): Buffer {
  const body = Buffer.concat([Buffer.from(type, "latin1"), data]);
  const chunk = Buffer.alloc(body.length + 8);
  chunk.writeUInt32BE(data.length, 0);
  body.copy(chunk, 4);
  chunk.writeUInt32BE(crc32(body), body.length + 4);
  return chunk;
}
