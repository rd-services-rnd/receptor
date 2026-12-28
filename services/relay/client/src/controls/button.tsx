import type { ComponentChildren } from "preact";
import { Icon, type IconName } from "./icon.tsx";

export enum ButtonLook {
  Plain = "",
  Ink = " ink",
  Danger = " danger",
  DangerInk = " danger-ink",
  Quiet = " quiet",
}

interface ButtonProps {
  look?: ButtonLook;
  icon?: IconName;
  label?: string;
  isBusy?: boolean;
  isDisabled?: boolean;
  isFirstFocus?: boolean;
  isExpanded?: boolean;
  type?: "button" | "submit";
  form?: string;
  onPress?: () => void;
  children?: ComponentChildren;
}

export function Button({ look = ButtonLook.Plain, icon, label, isBusy = false, isDisabled = false, isFirstFocus = false, isExpanded, type = "button", form, onPress, children }: ButtonProps) {
  const onClick = (event: MouseEvent) => {
    if (isBusy) return event.preventDefault();
    onPress?.();
  };
  return (
    <button class={`btn${look}${children === undefined ? " icon-only" : ""}`} type={type} form={form} disabled={isDisabled} aria-disabled={isBusy || undefined} aria-expanded={isExpanded} aria-label={label} title={children === undefined ? label : undefined}
      data-first-focus={isFirstFocus || undefined} onClick={onClick}>
      {isBusy ? <span class="spinner" aria-hidden="true" /> : icon !== undefined && <Icon name={icon} />}
      {children !== undefined && <span>{children}</span>}
    </button>
  );
}
