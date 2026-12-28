import type { ComponentChildren } from "preact";
import { useId, useLayoutEffect, useRef } from "preact/hooks";

interface DialogProps {
  title: string;
  isBusy?: boolean;
  onClose: () => void;
  children: ComponentChildren;
  actions: ComponentChildren;
}

const PAGE_TITLE_ID = "page-title";

function returnFocus(opener: Element | null): void {
  if (opener instanceof HTMLElement && opener.isConnected) opener.focus();
  if (document.activeElement === document.body) document.getElementById(PAGE_TITLE_ID)?.focus();
}

export function Dialog({ title, isBusy = false, onClose, children, actions }: DialogProps) {
  const titleId = useId();
  const box = useRef<HTMLDialogElement>(null);
  useLayoutEffect(() => {
    const dialog = box.current;
    if (dialog === null) return;
    const opener = document.activeElement;
    dialog.showModal();
    dialog.querySelector<HTMLElement>("[data-first-focus]")?.focus();
    return () => {
      dialog.close();
      requestAnimationFrame(() => returnFocus(opener));
    };
  }, []);
  const onCancel = (event: Event) => {
    event.preventDefault();
    if (!isBusy) onClose();
  };
  return (
    <dialog ref={box} class="dialog" aria-labelledby={titleId} onCancel={onCancel}>
      <h2 id={titleId}>{title}</h2>
      <div class="dialog-body">{children}</div>
      <div class="dialog-acts">{actions}</div>
    </dialog>
  );
}
