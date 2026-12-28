import { useId } from "preact/hooks";

interface TextFieldProps {
  label: string;
  value: string;
  error?: string | null;
  hint?: string;
  maxLength?: number;
  isCode?: boolean;
  isFirstFocus?: boolean;
  placeholder?: string;
  onChange: (value: string) => void;
}

export function TextField({ label, value, error = null, hint, maxLength, isCode = false, isFirstFocus = false, placeholder, onChange }: TextFieldProps) {
  const id = useId();
  const aboutId = `${id}-about`;
  return (
    <div class="field">
      <label for={id}>{label}</label>
      <input id={id} type="text" class={isCode ? "code-input" : undefined} value={value} maxLength={maxLength} placeholder={placeholder} required autocomplete="off" autocapitalize={isCode ? "characters" : "none"} spellcheck={false}
        aria-invalid={error !== null || undefined} aria-describedby={aboutId} data-first-focus={isFirstFocus || undefined} onInput={(event) => onChange(event.currentTarget.value)} />
      <p id={aboutId} class={error === null ? "note" : "field-error"} role={error === null ? undefined : "alert"}>{error ?? hint}</p>
    </div>
  );
}
