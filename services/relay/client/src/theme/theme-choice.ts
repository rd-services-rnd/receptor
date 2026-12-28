export enum Theme {
  System = "system",
  Light = "light",
  Dark = "dark",
}

export const THEME_LABELS: Record<Theme, string> = {
  [Theme.System]: "System",
  [Theme.Light]: "Light",
  [Theme.Dark]: "Dark",
};

const THEME_KEY = "receptor.theme";

export function parseTheme(value: string | null): Theme {
  return Object.values(Theme).find((theme) => theme === value) ?? Theme.System;
}

export function getStoredTheme(): Theme {
  try {
    return parseTheme(localStorage.getItem(THEME_KEY));
  } catch {
    console.warn("Theme unreadable");
    return Theme.System;
  }
}

export function saveTheme(theme: Theme): void {
  try {
    localStorage.setItem(THEME_KEY, theme);
  } catch {
    console.warn("Theme not kept");
  }
}

export function applyTheme(theme: Theme): void {
  document.documentElement.className = theme === Theme.System ? "" : theme;
}
