import type { ComponentChildren } from "preact";
import { useContext, useLayoutEffect } from "preact/hooks";
import { Button, ButtonLook } from "../controls/button.tsx";
import { IconName } from "../controls/icon.tsx";
import { ShellContext } from "./shell-context.ts";

interface PageProps {
  title: string;
  crumb?: ComponentChildren;
  actions?: ComponentChildren;
  children: ComponentChildren;
}

export function Page({ title, crumb, actions, children }: PageProps) {
  const { openMenu, isMenuOpen, strip } = useContext(ShellContext);
  useLayoutEffect(() => {
    document.title = `${title} · Receptor`;
  }, [title]);
  return (
    <main class="main">
      <header class="topbar">
        <span class="menu-button"><Button look={ButtonLook.Quiet} icon={IconName.Menu} label="Menu" isExpanded={isMenuOpen} onPress={openMenu} /></span>
        <div class="topbar-title">{crumb !== undefined && <span class="crumb">{crumb}<span aria-hidden="true"> /</span></span>}<h1 id="page-title" tabIndex={-1}>{title}</h1></div>
        {actions !== undefined && <div class="topbar-acts">{actions}</div>}
      </header>
      {strip}
      {children}
    </main>
  );
}
