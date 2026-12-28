import type { ComponentChildren } from "preact";
import { useEffect, useState } from "preact/hooks";

const MOVED = "receptor:moved";

export function goTo(path: string): void {
  if (path === location.pathname) return;
  history.pushState(null, "", path);
  dispatchEvent(new Event(MOVED));
}

export function usePathname(): string {
  const [pathname, setPathname] = useState(location.pathname);
  useEffect(() => {
    const onMove = () => setPathname(location.pathname);
    addEventListener("popstate", onMove);
    addEventListener(MOVED, onMove);
    return () => {
      removeEventListener("popstate", onMove);
      removeEventListener(MOVED, onMove);
    };
  }, []);
  return pathname;
}

function isPlainClick(event: MouseEvent): boolean {
  return event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey;
}

interface PageLinkProps {
  to: string;
  id?: string;
  class?: string;
  isCurrent?: boolean;
  onGo?: () => void;
  children: ComponentChildren;
}

export function PageLink({ to, id, class: className, isCurrent = false, onGo, children }: PageLinkProps) {
  const onClick = (event: MouseEvent) => {
    if (!isPlainClick(event)) return;
    event.preventDefault();
    onGo?.();
    goTo(to);
  };
  return <a href={to} id={id} class={className} aria-current={isCurrent ? "page" : undefined} onClick={onClick}>{children}</a>;
}
