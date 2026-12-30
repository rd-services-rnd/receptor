import type { PhoneFile } from "./phone-file.ts";
import { TILE_NAMES } from "./photo-sheet.ts";

const PETS = /^(cat|dog)-/;
const TILE_STEP = 7;
const HOURS_APART = 5;
const HOUR_MS = 3_600_000;
const ID_SPREAD = 2_654_435_761;
const ID_RANGE = 2 ** 32;

export interface PretendPhoto {
  id: string;
  time: string;
  tile: string;
}

export function listPhotos({ photos }: PhoneFile, now: string): PretendPhoto[] {
  const others = TILE_NAMES.filter((name) => !PETS.test(name));
  return Array.from({ length: photos?.count ?? 0 }, (_, index) => {
    const place = index + 1;
    const time = new Date(Date.parse(now) - place * HOURS_APART * HOUR_MS).toISOString().replace(".000", "");
    return { id: `f_${(place * ID_SPREAD % ID_RANGE).toString(16).padStart(8, "0")}`, time, tile: photos!.pets[place] ?? others[index * TILE_STEP % others.length] };
  });
}
