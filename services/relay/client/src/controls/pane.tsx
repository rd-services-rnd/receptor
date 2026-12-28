import type { ComponentChildren } from "preact";
import { useEffect, useId, useRef } from "preact/hooks";
import { Button, ButtonLook } from "./button.tsx";
import { IconName } from "./icon.tsx";

interface PaneProps {
  title: string;
  about?: ComponentChildren;
  backText: string;
  onClose: () => void;
  children: ComponentChildren;
}

export function Pane({ title, about, backText, onClose, children }: PaneProps) {
  const titleId = useId();
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => heading.current?.focus({ preventScroll: true }), []);
  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key !== "Escape" || event.defaultPrevented) return;
    event.preventDefault();
    onClose();
  };
  return (
    <aside class="pane" aria-labelledby={titleId} onKeyDown={onKeyDown}>
      <div class="pane-back"><Button look={ButtonLook.Quiet} icon={IconName.Back} onPress={onClose}>{backText}</Button></div>
      <div class="pane-head">
        <div class="pane-title"><h2 id={titleId} ref={heading} tabIndex={-1}>{title}</h2>{about !== undefined && <div class="sub">{about}</div>}</div>
        <span class="pane-close"><Button look={ButtonLook.Quiet} icon={IconName.Close} label="Close details" onPress={onClose} /></span>
      </div>
      {children}
    </aside>
  );
}

export function PaneSection({ title, children }: { title: string; children: ComponentChildren }) {
  return <section class="pane-sec"><h3>{title}</h3>{children}</section>;
}
