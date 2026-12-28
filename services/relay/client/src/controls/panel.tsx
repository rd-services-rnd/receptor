import type { ComponentChildren } from "preact";
import { useId } from "preact/hooks";
import { Icon, TONE_ICONS } from "./icon.tsx";
import type { Tone } from "./tone.ts";

interface PanelProps {
  title: string;
  about?: ComponentChildren;
  end?: ComponentChildren;
  foot?: ComponentChildren;
  children: ComponentChildren;
}

export function Panel({ title, about, end, foot, children }: PanelProps) {
  const titleId = useId();
  return (
    <section class="panel" aria-labelledby={titleId}>
      <div class="panel-head">
        <h2 id={titleId}>{title}</h2>
        {about !== undefined && <span class="about">{about}</span>}
        {end !== undefined && <div class="end">{end}</div>}
      </div>
      {children}
      {foot !== undefined && <div class="panel-foot">{foot}</div>}
    </section>
  );
}

export function Alert({ tone, title, acts, children }: { tone: Tone; title: string; acts?: ComponentChildren; children?: ComponentChildren }) {
  return (
    <div class={`alert ${tone}`}>
      <Icon name={TONE_ICONS[tone]} />
      <div class="alert-text"><p class="what">{title}</p>{children !== undefined && <div class="why">{children}</div>}</div>
      {acts !== undefined && <div class="acts">{acts}</div>}
    </div>
  );
}

export function Empty({ title, children }: { title?: string; children?: ComponentChildren }) {
  return <div class="empty">{title !== undefined && <p class="what">{title}</p>}{children}</div>;
}

export function Skeleton({ rows, label }: { rows: number; label: string }) {
  return <div class="skeleton" role="status"><span class="unseen">{label}</span>{Array.from({ length: rows }, (_, row) => <span key={row} class="bone" aria-hidden="true" />)}</div>;
}
