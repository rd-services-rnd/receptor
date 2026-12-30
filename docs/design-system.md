# Receptor design system

The look and voice of Receptor on Android. The app follows Android's own guidelines: Material 3 Expressive parts, colours, shapes and motion, used as Google ships them. The iPhone app follows Apple's. This page is the short reference. Where it and the code differ, the code wins and this page gets fixed. The `ui/` files are in `apps/android/broker/src/main/kotlin/app/receptor/broker/`. The rest are shared, in `apps/android/uikit/src/main/kotlin/app/receptor/uikit/`.

| File | Holds |
| --- | --- |
| `theme/ReceptorColors.kt`, `theme/Theme.kt`, `theme/Motion.kt` | Colour roles; type styles, sizes, radii; motion |
| `control/Buttons.kt`, `control/Chips.kt` | Buttons, pill; chips |
| `control/ReceptorSwitch.kt` | Switch |
| `page/MainNavigation.kt` | The bottom bar, and the side rail that replaces it in a wide window |
| `page/PageTitle.kt`, `page/TopBar.kt` | A page's title that collapses, and the plain top bar |
| `page/SectionLabel.kt`, `page/Group.kt` | Section label; group and card |
| `page/ListRow.kt`, `page/RadioRow.kt` | The row and the row to choose one of several |
| `page/Blocks.kt` | Banner, band, code block, steps, progress |
| `page/Fields.kt` | Field, field list |
| `sheet/Sheet.kt`, `sheet/ConfirmDialog.kt` | Sheet; dialog |
| `theme/Icons.kt` | The icon set |
| `ui/StateHeader.kt`, `ui/BrokerTopBars.kt`, `ui/Mark.kt` | State header, Home and request top bars, the mark |

Nothing outside `theme` picks a colour, a size or a typeface.

## The idea in five lines

1. **Colour is a claim about safety.** Green, amber and red are kept for four states and nothing else takes them. The website and documentation add one blue, for links only ([Links](#links)).
2. **Surfaces follow the phone; meanings never do.** Surfaces and the accent come from the wallpaper. State colours are fixed.
3. **Android's own parts first.** A Material part is used before one is drawn here, experimental parts included. At most one filled button per screen.
4. **Calm where consent happens.** The request screen uses few colours so the band, the warning and the one filled button are all that speak.
5. **If it can be removed without loss, it goes.** No gradients, shadows, illustrations, mascots or celebration. The one exception is the first page of set-up, where each example question has its own drawing.

## Colour

Toolkit: Jetpack Compose with Material 3. The scheme is Android's dynamic colour, light and dark. The roles below name what Receptor uses from it.

| Role | Material role | Used for |
| --- | --- | --- |
| `bg` | `surfaceContainer` | Pages |
| `sheet` | `surfaceContainer` (light), `surfaceContainerHigh` (dark) | Sheets, a step lighter than the page in dark so their edge shows |
| `surface` | `surfaceContainerLowest` (light), `surfaceBright` (dark) | Groups, cards and dialogs; code blocks and message previews on the page |
| `bar` | `surfaceContainerHighest` (light), `surfaceContainerHigh` (dark) | The bottom bar and side rail; the top bar once the page has scrolled |
| `divider` | `outlineVariant` | Progress track |
| `edge` | `outline` | The outline of buttons, chips and an information banner, the line before a row's switch, the sheet handle |
| `tonal` / `onTonal` | `secondaryFixedDim` / `onSecondaryFixed` (light), `secondaryContainer` / `onSecondaryContainer` (dark) | Small controls: tonal buttons, pills, step circles, a chosen chip, the current tab |
| `chosen` / `onChosen` | `secondaryFixed` / `onSecondaryFixed` (light), `secondaryContainer` / `onSecondaryContainer` (dark) | The chosen row |
| `text` | `onSurface` | Primary text and icons |
| `text2` | `onSurfaceVariant` | Second lines, captions, "Paused" |
| `accent` | `primary` | Filled button, a switch that is on, section labels, text buttons, progress bar |

| State colour | Light | Dark | Used for |
| --- | --- | --- | --- |
| `ok` | `#187042` | `#7BD9A4` | "On", a done tick, the mark's dot |
| `ask` / `askBg` | `#8A5100` / `#FFEFD6` | `#FFC06B` / `#4A3200` | Needs you, waiting, the band, warnings |
| `danger` / `dangerBg` | `#B3261E` / `#FCE4E1` | `#FFB4AB` / `#5C1A14` | Something is wrong, refused, destructive buttons |

The state colours are fixed and never shift with the wallpaper. Material's `error` roles take the `danger` values, so a Material part that shows an error matches.

**The four states.** None relies on colour alone.

| State | Colour | Always with |
| --- | --- | --- |
| On | `ok` | The word "On" |
| Paused | `text2` | The word "Paused" and its reason |
| Needs you | `ask` | A question-mark or warning icon |
| Something is wrong | `danger` | A barred-circle icon |

Rules: body text and state colours meet 4.5:1 on the page, a group and a bar in both themes. Outlines meet 3:1. In light, `ReceptorTheme` gives Material's own tonal parts the stronger `tonal` above, because the stock one can't be told apart from a bar; `ReceptorColorsTest` holds the ratios. A banner never relies on its fill; it always has a 1 dp edge in its state colour. Status and navigation bars are transparent over `bg`.

## Type

The phone's own faces: its headline face for State, Page title, Title and Section (Google Sans on a Pixel), its body face for the rest, system default as fallback. Seven styles, sizes in sp.

| Style | Size / line | Weight | Used for |
| --- | --- | --- | --- |
| State | 34 / 40, tracking −0.2 | Medium | "On" and "Paused" on Home. Nothing else |
| Page title | 30 / 36 | Medium | A page's title before it scrolls |
| Title | 22 / 28 | Regular | A page's title once it scrolls, sheet titles, the request's question |
| Section | 16 / 22 | Medium | Section labels |
| Body | 16 / 24 | Regular; Medium for row and card titles and buttons | Paragraphs, rows, buttons |
| Small | 14 / 20 | Regular; Medium for pills | Second lines, captions, chips |
| Mono | 13 / 20 | Regular, monospace | Commands and addresses. Nothing else |

Sentence case everywhere. The band is the one exception: capitals, tracking 0.6. Hierarchy comes from size and weight, never bold body text. Times and counts use tabular figures. Layouts hold at 1.3× and 2× text size.

## Space and shape

| Token | Value |
| --- | --- |
| Unit | 4 dp |
| Page margin; inside a group | 16 |
| Widest page, centred in a wider window | 640, margins included |
| Between sections | 24 |
| Label to its group; between stacked buttons | 8 |
| Touch target | 48 minimum |
| Row | 56 with one line, 72 with two |
| Between the rows of a group | 2 |
| Top bar | 64 |
| Button / pill / chip height | 56 / 40 / 32, Material's medium button, small button and filter chip |
| Icon | 24 |
| Narrowest window with a side rail | 600 |
| Field label column | 104 |
| Radius: groups, cards, banners | 20 |
| Radius: between the rows of a group | 4 |
| Radius: code blocks, message previews | 12 |
| Radius: sheets (top corners) | 28 |
| Buttons and pills | Fully rounded; the corners tighten while pressed |

No shadows inside the app. Depth is `surface` on `bg`, one level only: nothing inside a card or group gets a second rounded surface. A one-sentence status is a line of text, not a card. Grouping is shown by space and surface, not by more headings. Edge to edge, with predictive back.

A page keeps clear of the camera cutout and the system bars on every side. `pageColumn` and `PageListArea` in `uikit` hold the width and the side insets, so the top bar and the page always line up. The background and the scroll area still reach the edges. Buttons pinned below a page stay pinned while the window is at least 480 dp tall for its text size. In a shorter window they scroll with the page.

## Components

A closed set. Each is defined once and used everywhere, the request screen included.

| Component | Definition |
| --- | --- |
| Main navigation | `MainNavigation`. Material's short navigation bar with Home, Abilities and Activity, on `bar`: icon above a label. The chosen tab has a pill and a filled icon, or a heavier one where Material has no filled version. Choosing the open tab again scrolls it to the top. A Material wide rail at the start edge replaces the bar once the window is 600 dp wide. Only the three main pages show it, and they have no up arrow. Back from Abilities or Activity goes to Home. The same page opened over another page has an up arrow and no tabs |
| Page title | `PageTitle`. The up arrow and at most one action on a 64 dp bar, with the title in Page title below them. As the page scrolls, the title collapses into the bar, in Title. In a window too short for pinned buttons at its text size, the title starts in the bar. A title takes up to two lines. A page with no up arrow has no bar above its title, and its action sits beside the title |
| Top bar | 64 dp, or taller for a second line. On `bg` at the top of the page, changing to `bar` once scrolled. Setup: up arrow and Title. Home: mark, "Receptor", settings. Request: mark and "Receptor" in Small Medium |
| State header | "On" in `ok` or "Paused" in `text2` (State), the switch beside it, one Body line in `text2` beneath. The switch is named "Receptor" for screen readers in both states |
| Section label | Section, `accent`, 24 above, 8 below; optional quiet link at the end ("See all") |
| Group | Rows on `surface`, 2 dp apart, with the page showing between them. Radius 20 at the group's own corners, 4 between rows |
| Card | `surface`, radius 20, padding 16 |
| Saved for later | A card with one line in Body, a tonal pill and a quiet "Dismiss" at the end. No heading, icon or edge. It never counts as something that needs the owner |
| Decision page | `DecisionPage`. A page title close under the top bar, then the picture or choices, then the actions. The whole page scrolls together |
| Short page | `ShortPage`. A title, a sentence or two and the actions, with no picture and no choices. They stay together, with 45% of the unused space above them and 55% below |
| Row | Body Medium title, optional Small second line in `text2`, optional 24 dp icon level with the title's first line, optional trailing value, switch or pill. A row that opens a page has no arrow. A row that opens a page and also has a switch has a divider before the switch. In a list to choose from, the chosen row is filled with `chosen` and keeps the shape of its place in the group, so it meets its neighbours with no wedge of page between them. From 1.5× text size the value or pill moves below the text. The whole row is the target. While pressed, its corners round to 20, except on a request. In a sheet, rows sit directly on the sheet |
| Filled button | Material's medium button, in `accent`, optional icon. The one yes on a screen |
| Tonal button | Same size, `tonal` / `onTonal` |
| Outlined button | Material's outlined button at the same size. "Don't allow" is always this |
| Destructive button | Outlined, in `danger` |
| Two buttons side by side | `ButtonPair`. Equal widths. When either label doesn't fit on one line, they stack at full width |
| Pill | Material's small button, tonal. On a banner the first pill is filled |
| Quiet button | Material's text button, 48 dp target ("Something wrong? Pause") |
| Chip | Material's filter chip, with a tick when on. `MenuChip` opens a list, has a down arrow and is announced as a list, filled once something is chosen |
| Working row | `WorkingRow`. Material's loading indicator at 24 dp and one Body line in `text2`, announced when it appears |
| Switch | Material's switch, with a tick in the thumb when on |
| Banner | `askBg` or `dangerBg`, 1 dp edge in `ask` or `danger`, radius 20, padding 16, a 24 dp icon, Body Medium title, Small text, up to two pills at the end. News that needs nothing, such as an update or a missed request, is `surface` with a 1 dp `edge` and the mark (`BannerTone.Info`) |
| Band | A 4 × 20 dp `ask` bar, then Small Medium capitals in `ask`. Only on requests that leave the phone or can't be undone |
| Code block | Radius 12, padding 12, Mono, wraps, selectable. The one surface around a command or address: `surface` on a page or sheet, never inside a card |
| Quote block | As the code block on the page, in Body, for message previews. Never inside a card |
| Field list | Small `text2` label in a 104 dp column, Body value, baselines aligned. A list widens its one column to fit its longest label, up to 40% of its width, so every row lines up. Past that, and from 1.5× text size, every label in the list goes above its value. A single field keeps the 104 dp column, or puts a longer label above its value |
| Steps | 24 dp `tonal` circles with a number, level with the first line of the step, Body text, a pill each. Done: the number becomes a tick in `ok` |
| Progress | Material's linear indicator, `accent` on `divider`. The request clock turns `ask` in its last 20 seconds. The loading indicator only while Receptor is doing something: checking, downloading, installing, signing in. When the next step is the owner's, the line says what to do, with no indicator |
| Status line | Small words. A state that needs the owner (offline, paused, failed, needs you, ending) leads with an 8 dp dot in `ask` or `danger`. A normal, lasting state (connected, ready, signed in, no changes found) is plain `text2`, or nothing when the screen already shows it. `StatusLine` holds the rule |
| Sheet | Material's bottom sheet on `sheet`, so groups stand out on it as they do on a page, top radius 28, a 32 × 4 dp handle |
| Dialog | `ConfirmDialog`, over Material's alert dialog, on `surface`. A short question or notice that needs no fingerprint: a title, a sentence, and at most two text buttons with the answer nearest the edge. A destructive answer is in `danger`. A tap outside or back is the same as the dismiss button |
| Confirm sheet | `ConfirmSheet`. For an answer that asks for a fingerprint, gives an agent more access, or needs fields, choices or facts on show. A sheet with a Title, an optional Small `text2` line, fields and choice rows directly on the sheet with no panel behind them, then the one yes (filled, with the fingerprint icon when it asks for one, or destructive) above an outlined Cancel |
| Sheet warning | Inside a sheet, a warning sits on the sheet: a 24 dp warning icon in `ask`, a Body Medium title and optional Small text, with no fill, edge or radius (`SheetWarning`) |
| Empty state | One sentence in Body `text2` where the list would start, with the next action if there is one. No illustration |
| Acting pill | Over other apps: 36 dp, fixed near-black in light and near-white in dark, inverted like a Material snackbar, Small Medium, centred below the status bar, with a 48 dp touch area. A soft 6 dp shadow and a 1 dp edge keep it visible over an app of its own colour. The action, Stop, uses the phone's accent colour. A long agent name is shortened first; the action moves below the words only at large text sizes |

Pressed and disabled looks are Material's own. A focused button also has a 2 dp `text` ring.

Switches are for things that are on or off. Buttons are for things that happen.

A disabled button keeps the name of its action. When the owner has to choose something first, a line of text says so in the button's place.

## Icons and the mark

- **The mark:** a ring with a gap at the upper right and a dot seated in the gap: a receptor with something docked in it. On a 108-unit canvas: ring centred at (54, 54), radius 20, stroke 6, a 56° gap centred on 45°; dot radius 7 on the ring's path at 45°. In the app the ring is `text` and the dot is `ok`.
- **Launcher icon:** adaptive. Background `#10231C`, ring `#F3F6F4`, dot `#7BD9A4`, plus a one-colour layer for themed icons.
- **Interface icons:** Material Symbols Outlined, weight 400, 24 dp, as vector drawables (`ic_*.xml`). A chosen tab uses the filled version. An icon always sits beside words that confirm it. None is decoration.
- **Where icons go:** a leading icon on a row only when it tells rows apart: an app's own icon, an ability's icon, the plus on the row that adds to a list. Never the same glyph on every row. The fingerprint icon only on the button that asks for the fingerprint, and a tick only on something done. The mark stands for Receptor, in the top bar and beside what Receptor itself did, never as an ornament above a heading.

## Motion

Alive and physical, and only where something changes.

| What | Motion |
| --- | --- |
| Something moves or changes size | `moveMotion`: Material's expressive spring for movement |
| Something fades or changes colour | `fadeMotion`: Material's expressive spring for effects |
| A Material part | Its own motion |
| A request opening | 200 ms: rise 16 dp and fade, so its timing is known before arming starts |
| Arming | 800 ms |

Everything is skipped when Android's "Remove animations" is on, except arming. **Arming is a safeguard, not motion:** a request's answers ignore taps for 800 ms from the moment they are actually on screen, drawn at 40% with a left-to-right fill.

## Voice

Plain, short, British spelling. Two parties, two words: **you** and **agents** (or the connection's name, such as "Claude").

| Say | Not |
| --- | --- |
| On / Paused | off, killed, kill switch |
| Pause / Resume | switch off, switch on |
| Connection | client, session |
| Disconnect | revoke |
| Read only / Read and act | scope names |
| Ability | permission, special access |
| Request; Asking | approval, confirm |
| Acts on this phone | tier 2 |
| Leaves this phone / Can't be undone | tier 3, outbound |
| Hidden apps; People | deny-list; allow-list |
| Activity | audit log |
| Receptor Code | Shell, runtime, connection service |

- Requests are a sentence about who wants what: "Claude wants to make a call". Answers say what they do: "Approve with fingerprint", "Don't allow".
- Activity is one line per thing done, in the past tense: "Sent 2 texts to Alex Example", "Couldn't read location". A refusal says why and offers the fix on the same line ("Location is turned off in Abilities", with "Turn on").
- Nothing is marked as wrong for being off. No exclamation marks, no praise, no apology.
- Tier numbers, scope names, IDs and package names stay in code and `--json`. The owner sees them only inside an "exact command" block.
- An app ID or permission name on a review sheet or a picker row goes through `toWrappingName`, so it wraps after a dot or an underscore and never inside a word.

## For the web

The same tokens as CSS, for pages about Receptor. Use a geometric sans (Google Sans or the system UI face) and a monospace for commands.

```css
:root {
  --bg: #F0F0F0; --surface: #FFFFFF; --divider: #E2E2E2; --edge: #757575; --tonal: #E2E2E2;
  --text: #1B1B1B; --text2: #5E5E5E; --ink: #1B1B1B; --on-ink: #FFFFFF;
  --ok: #1B7F4B; --ask: #9A5B00; --ask-bg: #FFEFD6; --danger: #B3261E; --danger-bg: #FCE4E1;
  --r-group: 20px; --r-code: 12px; --r-sheet: 28px; --r-full: 999px;
}
@media (prefers-color-scheme: dark) {
  :root {
    --bg: #1B1B1B; --surface: #303030; --divider: #464646; --edge: #909090; --tonal: #464646;
    --text: #F0F0F0; --text2: #ABABAB; --ink: #F0F0F0; --on-ink: #1B1B1B;
    --ok: #7BD9A4; --ask: #FFC06B; --ask-bg: #4A3200; --danger: #FFB4AB; --danger-bg: #5C1A14;
  }
}
```

The web scale uses `--type-small`, `--type-body`, `--type-lead`, `--type-title`, `--type-section`, `--type-page` and `--type-code` for font sizes. Lead, section and page sizes respond to the viewport. `--space-1` through `--space-8` are multiples of 0.25rem, from 0.25rem to 2rem. `--touch` is 48px. `--stroke` is the 1.5px line weight of drawn icons, and `--chevron` is the 0.5em box of the disclosure chevron. `--section` controls the space between sections and changes at narrower widths. The existing colour, radius, page width, margin and motion tokens remain available in `site.css`. Keyboard focus uses a visible outline, including in forced colours. Reduced motion removes button press transforms.

### Links

Green, amber and red are kept for safety. One blue hue marks links on the website and in the documentation, and nothing else: never a state, a switch, a banner or a button. A link never takes a safety colour. The app has no link blue.

| Token | Light | Dark | Used for |
| --- | --- | --- | --- |
| `--link` | `#0B66D5` | `#1484FF` | Links in sentences and table cells, and links standing alone |
| `--link-low-contrast` | `#0B57B0` | `#8AB8F5` | The same links where `--link` can't be told apart or read |

| Where | Treatment |
| --- | --- |
| In a sentence, a list of prose or a table cell | `--link`, no underline. Hover and keyboard focus: a 1px underline |
| Standing alone after a passage ("How permissions work") | `link-onward`: `--link`, medium weight, a trailing arrow drawn by the stylesheet, a 48px target. Hover and keyboard focus: underlined |
| Something to do, such as a download or an install choice | A button: outlined or tonal, `compact` in a row. Never a bare link |
| Header, footer, docs sidebar, contents list, breadcrumb | Plain. `text`, or `text2` for the footer, breadcrumb and legal contents. Hover: underlined |
| The current page | A mark that isn't colour: a 2px line under it in the header, a bar and `tonal` fill in the docs sidebar |
| A card, tile or image that is a link | No underline. The surface, icon or picture is the target |

With no underline, the colour alone tells a link from the words around it, so it needs 3:1 against them (WCAG 1.4.1) as well as 4.5:1 on its background (WCAG 1.4.3). No blue reaches 3:1 against `text2`, and on a dark `surface` no colour reaches both. In grey text and on cards, links therefore use `--link-low-contrast`, and links in sentences add a faint underline in the same blue that reaches 3:1 on its own. `links.css` lists the containers this applies to. A new block of grey text or a new card that holds links joins that list. Nothing else does.

Printed links are underlined. Every link keeps the focus outline.

`site/src/assets/links.css` holds all of these. No other stylesheet sets a link's colour or any text decoration. `site/test-links.py` checks the stylesheets and the markup of every built page. `site/link-check.mjs` measures every link on every page in a browser, in light and dark, and fails on low contrast, on a missing focus or hover sign, on an arrow link whose target is under 48px or overlaps another, and on `--link-low-contrast` where `--link` would pass. `site/test.sh` runs both.
