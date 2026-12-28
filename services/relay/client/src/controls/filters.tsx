import { useId } from "preact/hooks";
import { Icon, IconName } from "./icon.tsx";

export function SearchField({ label, value, onChange }: { label: string; value: string; onChange: (value: string) => void }) {
  return (
    <label class="search">
      <Icon name={IconName.Search} />
      <span class="unseen">{label}</span>
      <input type="search" placeholder={label} value={value} autocomplete="off" spellcheck={false} onInput={(event) => onChange(event.currentTarget.value)} />
    </label>
  );
}

export interface FilterChoice<K extends string> {
  key: K;
  label: string;
  count?: number;
}

interface FilterButtonsProps<K extends string> {
  label: string;
  choices: readonly FilterChoice<K>[];
  chosen: K;
  onChoose: (key: K) => void;
}

export function FilterButtons<K extends string>({ label, choices, chosen, onChoose }: FilterButtonsProps<K>) {
  return (
    <div class="filters" role="group" aria-label={label}>
      {choices.map(({ key, label: text, count }) => (
        <button key={key} type="button" class="filter" aria-pressed={key === chosen} onClick={() => onChoose(key)}>{text}{count !== undefined && <span class="count">{count}</span>}</button>
      ))}
    </div>
  );
}

export interface SelectOption {
  value: string;
  text: string;
}

export function SelectField({ label, options, value, onChange }: { label: string; options: readonly SelectOption[]; value: string; onChange: (value: string) => void }) {
  const id = useId();
  return (
    <span class="select">
      <label class="unseen" for={id}>{label}</label>
      <select id={id} value={value} onChange={(event) => onChange(event.currentTarget.value)}>
        {options.map((option) => <option key={option.value} value={option.value}>{option.text}</option>)}
      </select>
    </span>
  );
}
