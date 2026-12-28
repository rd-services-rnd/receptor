export function expectedAuthPage(title: string, content: string): string {
  return `<!doctype html><html lang="en-GB"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title} · Receptor</title><style>:root{--bg:#F0F0F0;--surface:#FFFFFF;--sidebar:#E8E8E8;--raised:#F7F7F7;--divider:#E2E2E2;--edge:#757575;--tonal:#E2E2E2;
--text:#1B1B1B;--text2:#5E5E5E;--ink:#1B1B1B;--on-ink:#FFFFFF;--ok:#1B7F4B;--ask:#9A5B00;--ask-wash:#FFF6E8;--danger:#B3261E;
--danger-wash:#FDF0EE;--select:#E4E4E4;color-scheme:light}@media(prefers-color-scheme:dark){:root{--bg:#1B1B1B;--surface:#242424;--sidebar:#161616;--raised:#2B2B2B;--divider:#363636;--edge:#909090;--tonal:#3A3A3A;
--text:#F0F0F0;--text2:#ABABAB;--ink:#F0F0F0;--on-ink:#1B1B1B;--ok:#7BD9A4;--ask:#FFC06B;--ask-wash:#2E2410;--danger:#FFB4AB;
--danger-wash:#2E1714;--select:#303030;color-scheme:dark}}
*,*::before,*::after{box-sizing:border-box}html,body{margin:0;min-height:100%}[hidden]{display:none!important}
body{font:14px/20px "Google Sans",system-ui,-apple-system,"Segoe UI",Roboto,"Noto Sans",Arial,sans-serif;color:var(--text);background:var(--bg);font-variant-numeric:tabular-nums;-webkit-font-smoothing:antialiased;min-height:100dvh;display:flex;flex-direction:column;align-items:center;padding:24px 16px}
a{color:inherit}button,input{font:inherit;color:inherit}
.card{width:100%;max-width:440px;margin:auto 0;background:var(--surface);border:1px solid var(--divider);border-radius:16px;padding:24px;overflow-wrap:anywhere}
.brand{display:flex;align-items:center;gap:8px;font-weight:500;font-size:15px;margin-bottom:18px}
.brand svg{width:22px;height:22px;flex:none}.mark-ring{fill:none;stroke:currentColor;stroke-width:6}.mark-dot{fill:var(--ok)}
h1{font-size:20px;line-height:26px;font-weight:500;margin:0 0 8px;letter-spacing:-0.01em}
.lead{margin:0 0 18px;color:var(--text2);font-size:14px;line-height:20px}.lead:last-child{margin-bottom:0}
.choice-list{display:flex;flex-direction:column}
.choice{display:flex;align-items:center;gap:12px;width:100%;min-height:54px;padding:11px 0;border:0;background:transparent;text-decoration:none;text-align:left;cursor:pointer;transition:background-color .15s,border-color .15s}
.choice+.choice{border-top:1px solid var(--divider)}
.choice:hover{background:var(--raised)}
.choice:focus-visible,.choice:has(input:focus-visible){outline:2px solid var(--ink);outline-offset:1px}
.choice:has(input:checked){background:var(--raised)}
.choice input[type=radio]{flex:none;width:16px;height:16px;margin:0;accent-color:var(--ink);cursor:pointer}
.choice-body{display:flex;flex-direction:column;gap:2px;min-width:0;flex:1}
.choice-title{font-weight:500;font-size:14px;line-height:20px;color:var(--text)}
.choice-sub{font-size:12.5px;line-height:17px;color:var(--text2)}
form{display:flex;flex-direction:column;gap:16px}
.field{display:flex;flex-direction:column;gap:6px}
.field-label{font-size:12.5px;font-weight:500;color:var(--text2);padding:0}
fieldset.choices-group{border:0;margin:0;padding:0;display:flex;flex-direction:column;gap:8px}
fieldset.choices-group legend{margin-bottom:2px}
.field-note{margin:0;font-size:12.5px;line-height:17px;color:var(--text2)}
.code-input{width:100%;min-height:44px;padding:10px 14px;border:1px solid var(--edge);border-radius:10px;background:var(--bg);color:var(--text);font-family:ui-monospace,"SF Mono","Roboto Mono",Menlo,Consolas,monospace;font-size:16px;line-height:22px;letter-spacing:.08em;text-transform:uppercase}
.code-input:focus{outline:2px solid var(--ink);outline-offset:-1px;border-color:var(--ink)}
.code-input::placeholder{color:var(--text2);opacity:.65;letter-spacing:.08em}
.actions{display:flex;flex-wrap:wrap;gap:8px;margin-top:4px}
.btn{display:inline-flex;align-items:center;justify-content:center;width:100%;min-height:46px;padding:10px 20px;border-radius:999px;border:1px solid var(--edge);background:transparent;color:var(--text);font-size:14px;font-weight:500;text-decoration:none;cursor:pointer;transition:opacity .15s,background-color .15s}
.btn.primary{border-color:transparent;background:var(--ink);color:var(--on-ink)}
.btn:hover{opacity:.9}.btn:focus-visible{outline:2px solid var(--ink);outline-offset:2px}
.status-row{display:flex;align-items:center;gap:10px;color:var(--text)}
.spinner{width:16px;height:16px;border-radius:50%;border:2px solid var(--divider);border-top-color:var(--ink);animation:spin .8s linear infinite;flex:none}
#sign-in{min-width:0;max-width:100%}
@keyframes spin{to{transform:rotate(360deg)}}
@media(prefers-reduced-motion:reduce){.spinner{animation:none;border-top-color:var(--ink);border-right-color:var(--ink)}}
@media(max-width:420px){body{padding:16px 12px}.card{padding:20px 16px}}</style></head><body><main class="card"><div class="brand"><svg viewBox="24 24 60 60" aria-hidden="true"><path class="mark-ring" d="M73.13 48.15A20 20 0 1 1 59.85 34.87"/><circle class="mark-dot" cx="68.14" cy="39.86" r="7"/></svg><span>Receptor</span></div><h1>${title}</h1>${content}</main></body></html>`;
}

export const AUTH_HEADERS = [
  ["cache-control", "no-store"],
  ["content-security-policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"],
  ["content-type", "text/html; charset=utf-8"],
  ["referrer-policy", "same-origin"],
  ["x-content-type-options", "nosniff"],
];
