import { readFileSync } from "node:fs";
import { decodePng, encodePng, type Picture } from "./png.ts";

const TILES_PER_ROW = 8;
export const TILE_NAMES = (JSON.parse(readFileSync(new URL("tiles.json", import.meta.url), "utf8")) as { name: string }[]).map(({ name }) => name);
const COLUMNS = 8;
const GAP_PX = 6;
const DIGIT_SCALE = 4;
const DIGIT_WIDTH = 3;
const DIGIT_HEIGHT = 5;
const GLYPHS = ["111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001", "111100111001111", "111100111101111", "111001001001001", "111101111101111", "111101111001111"];
let tiles: Picture | null = null;

export function drawSheet(names: string[]): Buffer {
  const side = tileSide();
  const columns = Math.min(names.length, COLUMNS);
  const rows = Math.ceil(names.length / columns);
  const sheet = createPicture(columns * (side + GAP_PX) + GAP_PX, rows * (side + GAP_PX) + GAP_PX);
  for (const [index, name] of names.entries()) {
    const left = GAP_PX + (index % columns) * (side + GAP_PX);
    const top = GAP_PX + Math.floor(index / columns) * (side + GAP_PX);
    copyTile(name, sheet, left, top, 1);
    drawNumber(sheet, index + 1, left, top);
  }
  return encodePng(sheet);
}

export function drawPhoto(name: string, scale = 4): Buffer {
  const photo = createPicture(tileSide() * scale, tileSide() * scale);
  copyTile(name, photo, 0, 0, scale);
  return encodePng(photo);
}

function readTiles(): Picture {
  return tiles ??= decodePng(readFileSync(new URL("tiles.png", import.meta.url)));
}

function tileSide(): number {
  return readTiles().width / TILES_PER_ROW;
}

function createPicture(width: number, height: number): Picture {
  return { width, height, rgb: Buffer.alloc(width * height * 3) };
}

function copyTile(name: string, to: Picture, left: number, top: number, scale: number): void {
  const number = TILE_NAMES.indexOf(name);
  if (number < 0) throw new Error(`There is no tile called ${name}`);
  const from = readTiles();
  const side = tileSide();
  const fromLeft = (number % TILES_PER_ROW) * side;
  const fromTop = Math.floor(number / TILES_PER_ROW) * side;
  for (let y = 0; y < side * scale; y++) for (let x = 0; x < side * scale; x++) {
    const at = ((fromTop + Math.floor(y / scale)) * from.width + fromLeft + Math.floor(x / scale)) * 3;
    from.rgb.copy(to.rgb, ((top + y) * to.width + left + x) * 3, at, at + 3);
  }
}

function drawNumber(sheet: Picture, number: number, left: number, top: number): void {
  const digits = [...String(number)].map((digit) => GLYPHS[Number(digit)]);
  const width = digits.length * (DIGIT_WIDTH + 1) + 1;
  for (let y = 0; y < (DIGIT_HEIGHT + 2) * DIGIT_SCALE; y++) for (let x = 0; x < width * DIGIT_SCALE; x++) {
    const column = Math.floor(x / DIGIT_SCALE) - 1;
    const row = Math.floor(y / DIGIT_SCALE) - 1;
    const digit = digits[Math.floor(column / (DIGIT_WIDTH + 1))];
    const isInk = digit !== undefined && column >= 0 && row >= 0 && row < DIGIT_HEIGHT && column % (DIGIT_WIDTH + 1) < DIGIT_WIDTH
      && digit[row * DIGIT_WIDTH + column % (DIGIT_WIDTH + 1)] === "1";
    sheet.rgb.fill(isInk ? 0xff : 0, ((top + y) * sheet.width + left + x) * 3, ((top + y) * sheet.width + left + x) * 3 + 3);
  }
}
