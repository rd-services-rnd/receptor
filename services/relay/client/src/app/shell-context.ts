import { type ComponentChildren, createContext } from "preact";

export interface ShellParts {
  isMenuOpen: boolean;
  openMenu: () => void;
  strip: ComponentChildren;
}

export const ShellContext = createContext<ShellParts>({ isMenuOpen: false, openMenu: () => {}, strip: null });
