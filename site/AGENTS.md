# site

The marketing site at receptor.sh and documentation at docs.receptor.sh. Plain HTML and CSS, no framework and no npm packages in what ships. `package.json` pins only the browser that `test.sh` checks the headers and links with and `draw-images.mjs` draws with.

## Layout

| Path | Holds |
| --- | --- |
| `src/layout.html`, `src/docs-layout.html` | The marketing and documentation page frames |
| `src/docs/*.html` | Documentation routes, with the same title and description lines as marketing pages |
| `src/pages/*.html` | One file per route. Line 1 is `title: …`, line 2 is `description: …`, the rest is the page body |
| `src/partials/*` | Pieces inserted where a line holds `{{name}}`: the mark, the install QR code, the fair-use sentence |
| `{{repository}}` | The address of the public repository, from `receptor.repository` in `apps/android/gradle.properties`. It works inside a line |
| `src/check-prompts.json` | What the Ask Claude, Ask ChatGPT and Copy prompt buttons ask on the security, pricing and terms pages. `build-prompts.py` puts them where a page holds `{{check-prompt}}`. `{{setup-prompt}}` holds the self-hosting prompt, read from `docs/self-hosted-relay.md` |
| `src/assets/` | Copied as is: `site.css`, `links.css`, `device.js`, the icons, `_headers`, `.well-known/security.txt` |
| `src/assets/social/`, `src/docs-social/` | The link preview images, one for marketing and one per guide. `draw-images.mjs` draws them from `src/social-card.html` |
| `src/assets/media/` | Real screenshots and Android app icons. When the dashboard changes, retake `dashboard/` with `npx tsx test/browser/site-screenshots.ts <folder>` in `services/relay`, which runs the real dashboard with demo data. `risk/home.webp` is the Android Home screen from `PictureInstrumentation`, with Code and Screen on, one agent in Autopilot and only demo data |
| `build.sh` | Assembles marketing in `dist/` and documentation in `dist-docs/` |
| `build-search.py` | Fills `{{search-head}}` in both layouts and writes `sitemap.xml` and `robots.txt` for both sites |
| `build-llms.py` | Writes marketing's `llms.txt` and the Markdown copies of its main pages |
| `wrangler.json` | The `receptor-site` Worker: static assets on `receptor.sh` and `www.receptor.sh` |
| `wrangler.docs.json` | The `receptor-docs` Worker: static assets on `docs.receptor.sh` |

A `{{name}}` line is replaced whole, so a partial always sits on its own line.

## Rules

- Tokens come from `docs/design-system.md` (For the web). Colour is a claim about safety: green only in the mark's dot, amber only on the one request shown. One blue marks links and nothing else.
- Product visuals are real captures of the app from an emulator, never drawn or mocked. A plain device outline (`.device`) around them is fine; fake web or app chrome is not.
- The homepage's example chats are transcripts in the site's own tokens: the question as a bubble, Receptor's tool call as a card with a small phone icon, then the answer. No device frames, status bars, headers or composers around them. `test.sh` pins this.
- Captures use neutral demo content only: fictional businesses as senders, no personal data and no people's names. Do Not Disturb on, the status bar cropped off.
- Marketing pages explain what Receptor does and make its safety controls visible. Link to security and documentation where they help. Payment providers and legal process stay on the legal pages.
- Each AI app the docs say works has its own guide in `src/docs/`. `/connections#clients` lists them and the steps live only in the guide. They follow the AI app's current help page, so open that page before you change a step. The Claude Code command also matches `ConnectClient` in the Android app and `ConnectApp` in the iPhone app.
- Keep documentation distinct from marketing, with practical examples and compact navigation. Routes come from `src/pages/` and `src/docs/`. Keep Explore, setup, developer, security and pricing, and dashboard routes distinct. Introduce each concept before using its label on every entry page.
- Mobile chrome is checked in a browser, not on a contact sheet. `site/test.sh` always runs `chrome-check.mjs` and fails when its browser is missing; never add a way to skip it. The Site job in `.github/workflows/site.yml` runs it on every PR that changes `site/`, `docs/design-system.md` or `protocol/commands.json`; don't merge a site PR without that job passing. The check opens both headers at 360, 390 and 430 pixels in both themes, with each menu closed and open. It fails on sideways scroll, items leaving the header or viewport, misaligned header items, touch targets under 48 pixels, overlaps, a browser's own disclosure marker, and a chevron that is text, has no stroke, isn't a square icon box or doesn't turn when open. Chromium can't show WebKit's marker, so `test.sh` also requires the component to hide it. It writes the header crops to `site/dist-chrome/`, and the job uploads them as `site-header-crops`; look at them before merging. Header and docs menus use the `.disclosure` component in `site.css`; never draw a chevron with a text glyph. Accordions inside a page keep their plus and minus.
- Links follow "Links" in `docs/design-system.md`. Only `links.css` styles them. `test-links.py` checks the markup and `link-check.mjs` measures the contrast of every link and the target of every arrow link in a browser; `test.sh` always runs both. Fix a failure by changing the page or the container list in `links.css`, never by lowering a limit.
- One filled button per view. "Coming soon" is a disabled outlined button.
- The fair-use numbers live once, in `src/partials/fair-use.html`, and match `FAIR_USE` in `services/relay/src/limits.ts`.
- The check prompts ask for a real check, never a good review. `sourceIsPublic` in `src/check-prompts.json` is `true` only while anyone can open the repository. It adds the source code to each prompt and to the words above the buttons, and shows the self-hosting section on the pricing page. The repository name comes from `receptor.repository`. `test-prompts.py` checks both settings.
- What the pages say about modes and risk levels matches `core/policy` (`AgentMode`, `RiskSummary`, `RiskyAbilityId`) and `core/features/Features` in the Android app, and `ModeOption` in the iPhone app. The iPhone has no risk level.
- Every page needs its own title and a description of 110 to 155 characters. A guide's title is the same as its heading, and the docs layout adds " - Receptor docs".
- After changing a guide's title, the homepage heading, the mark or `src/social-card.html`, run `node site/draw-images.mjs` with Google Sans installed and commit the images. Each image stores the title it shows, and `test-search.py` fails when that differs from the page.
- Structured data and `llms.txt` claim only what the pages say today. No ratings or store links. While the iPhone app needs an invitation, the app's structured data covers Android only. When it opens to everyone, change `build-llms.py` with the pages, and add `'iPhone': 'iOS 26 or later'` to `OPEN_TO_EVERYONE` in `build-search.py`. The checks in `test-search.py` change with it.
- The not-found pages and `/account/delete` stay out of search: `UNLISTED` in `build-search.py` holds the list. A new route also joins `INDEXED` in `test-search.py`, and a marketing one joins `MARKETING_ORDER`, which follows the site's navigation.
- `security.txt` expires. `test-search.py` fails 60 days before. Check that the contact still works, then set `Expires` to a date within a year.
- No comments, no analytics, no third-party scripts or fonts.
- Write for someone who has never heard of Receptor. A heading or question uses the words a newcomer would use, such as "Do I need to pay?", never one of Receptor's own terms. The first sentence under a question answers it.
- Say plainly what Receptor does, then give an example. Label examples as examples. Use roles ("your sister") rather than invented people.
- State limits and privacy trade-offs where people decide, once, and link to the detail.
- In example chats, the person says something they'd really say without knowing how Receptor works. The reply answers it and claims only what the agent could check.
- Use short sentences, British spelling, straight quotes and sentence-case headings. No sales words, no em dashes, no bold labels in front of every bullet.
- Before a site PR, have someone who didn't write it read the changed pages aloud, on a phone and on a computer.

## Build and deploy

```sh
(cd site && npm ci && npx playwright-core install --only-shell chromium)
site/test.sh
cd site
../services/relay/node_modules/.bin/wrangler deploy --dry-run --config wrangler.json
../services/relay/node_modules/.bin/wrangler deploy --dry-run --config wrangler.docs.json
../services/relay/node_modules/.bin/wrangler deploy --config wrangler.json
../services/relay/node_modules/.bin/wrangler deploy --config wrangler.docs.json
```

The site carries no APKs. Every download on the install page is a file on the repository's latest release, so publish that release first. [Publish a release](../docs/building.md#publish-a-release) says how. The file names are the same on every release, so a new version needs no change to the site. Never commit APKs.

Deploying uses the relay's pinned Wrangler (`cd services/relay && npm ci` first) and needs `CLOUDFLARE_ACCOUNT_ID` set to the relay's account. The check builds both sites and checks local and cross-site links and anchors, video posters, required pages, unresolved tokens, legal exclusions, docs assets and that the install page links exactly the 13 APKs on the latest release. Review both generated directories, routes, canonical links and security headers before deploying. Deploy only from main. Check that all 13 downloads work on the live install page. Build from a full clone: a shallow one has no page dates, so the sitemap and structured data leave them out. Deploy the Workers separately. Merging doesn't deploy them.

The docs build runs `build-docs.py` after rendering. It uses the grouped docs navigation to order every guide, adds stable IDs to headings that need them, and writes Markdown, `llms.txt`, `llms-full.txt` and `search-index.js` from each page's main content. Every guide must appear in the navigation. `test-docs.py` checks the generated assets and search anchors. The build copies `src/docs-search.js` to `search.js` and generates the command catalogue from `protocol/commands.json`.
