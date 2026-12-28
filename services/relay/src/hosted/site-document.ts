import { escapeHtml } from "../owner/owner-pages.ts";

export type SiteBlock =
  | { kind: "heading"; text: string }
  | { kind: "text"; text: string }
  | { kind: "list"; items: string[] };

export interface SiteLink {
  text: string;
  href: string;
}

export function buildSiteBlocks(blocks: SiteBlock[]): string {
  return blocks.map(buildSiteBlock).join("\n");
}

function buildSiteBlock(block: SiteBlock): string {
  switch (block.kind) {
    case "heading": return `<h2>${escapeHtml(block.text)}</h2>`;
    case "text": return `<p>${escapeHtml(block.text)}</p>`;
    case "list": return `<ul>${block.items.map((item) => `<li>${escapeHtml(item)}</li>`).join("")}</ul>`;
  }
}

export function buildSiteLinks(links: SiteLink[]): string {
  return `<nav>${links.map((link) => `<a href="${escapeHtml(link.href)}">${escapeHtml(link.text)}</a>`).join(" · ")}</nav>`;
}
