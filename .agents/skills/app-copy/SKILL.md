---
name: app-copy
description: Review owner-facing text across the base app, modules, notifications and dashboard against the house copy standard, and check each string in place at real width. Use on every PR that adds or changes owner-facing text, in finish-branch, and for a full copy review. Reviews only; never edits.
---

# App copy review

The test for every string: **would a real app, written by people for people, print this on this screen?** Think of Pixel Settings, iOS Settings, Monzo. Compare each line with what an ordinary app said on the same kind of screen before 2020. If it reads like the app explaining itself, it fails, however accurate it is.

This skill reviews and proposes. It never edits a file. The author applies the rewrites.

## Scope

Owner-facing text is anything the owner reads:

- `apps/android/broker/src/main/res/values/strings.xml` and the runtime's `strings.xml`;
- owner text typed in Kotlin: mode labels and subtitles (`AgentMode`), `ModeText`, risk-card reasons (`RiskSummary`), risky-switch titles (`Risks`), `Outbound` nouns, `Describe` titles, `Installer` and update messages that reach Home or Settings;
- notification titles and bodies, fingerprint prompt titles, sheet text;
- the owner's dashboard in `services/relay`.

Agent-facing text (`receptor` output, refusal messages, help) is out of scope, except where Activity shows it to the owner. The website follows the wording rules in `site/AGENTS.md`.

No line is exempt. Old lines, lines inside a fold such as Learn more, and lines called legal are checked like new ones.

What to review:

- **Diff mode** (a PR, finish-branch): every owner-facing string the diff adds or changes, from `git diff origin/main...HEAD`, and every other line on the screens it changes. Include Kotlin literals and `Outbound` or `AgentMode` fields, not only `strings.xml`.
- **Sweep mode** (a full copy review) covers all owner-facing copy on the current tree, including unchanged strings. Inventory Android resources and plurals across every app and module, raw module declarations, Kotlin labels and formatted messages, notification channels and bodies, and dashboard markup, scripts, empty states and errors. Trace shared text to each place it appears. Include generated Activity lines and permission prompts. Review every item in context, even when it passes the length check. Record coverage by surface, flag anything unseen and attach before and after shots for changed screens. A diff or keyword search alone cannot establish coverage.
- **List mode** (a planning document or a specific list): the strings named, or every owner-facing string changed between two commits.

## How to review one string

1. **Find where it shows.** Grep the key or literal to the composable or notification. Note the screen, the title above it, the siblings beside it and the button below it.
2. **Read the code that decides it.** Know what is true: which modes it shows in, what fills each `%1$s`, which counts (0, 1, many). A string that is false is the worst finding.
3. **Read it with its neighbours.** Title and body must not say the same thing. Siblings in a list share one shape and length.
4. **Apply the rules below.** Name the rule each finding breaks.
5. **See it in place** at real width, with real arguments. `references/in-place.md` says how. A string nobody has seen on a screen is unverified; say so.
6. **Propose the rewrite.** Write the replacement in full, with its placeholders. Check it against the same rules and the same screen.

## The rules

Each rule has real before-and-after pairs in `references/pairs.md`.

1. **Say what is true for the owner now.** State the fact or the choice. Don't explain how Receptor works inside, why it was built that way, or what the switches do mechanically.
2. **Leave out the technology.** Skip explanations of servers, relays, tunnels, hosting providers and where data travels. Name a setting the owner actually configures when needed.
3. **Avoid self-reference.** A label names the thing. Cut product narration, account plumbing, defensive negatives and explanations of what the product is not.
4. **Say a privacy fact once, in one plain line, and link the Privacy Policy.** Put it where the owner decides. What we could do, hosting company names and threat models belong in the policy, not the app. Before you cut a privacy fact, check that the policy or the help pages state it, and ask the owner.
5. **Prefer the label alone.** Most rows need no description. A necessary subtitle fits one short line and at most 12 words. A warning is one sentence. Check the rendered width even when the word count passes.
6. **No directions the screen already gives.** Don't tell the owner which mode to choose or which page to open ("Choose another mode to stop it", "open Customise on its page"). Give a button, or nothing.
7. **Say it once.** A title and the line under it never restate each other. Don't name the agent twice in one card. Don't open with a label and colon that the next sentence repeats ("Read only: beta can't act. beta can't…").
8. **Complete thoughts.** No dangling qualifiers ("even after reading": reading what?) and no clause bolted on with a comma to cover an edge case. If the edge case matters, it is its own line or its own string.
9. **The owner's words, not the code's.** Use the app's own names: mode names, ability names, Activity, Customise, "content from others". Not internals: exec, taint, Shell, slot, journal, "external text", "types" for a tap or a keystroke, "steered", "affected agents".
10. **Siblings match.** A new risk reason reads like the reasons beside it ("beta runs code", "beta uses any app you haven't hidden"). A new Ask row reads like the rows above it. Same subject, same tense, same length.
11. **Don't claim more than is true.** "No changes found", not "Log verified". "See what Receptor did", not "See every action". One string must be true in every state it shows in.
12. **Keep the fact, not the wording.** State the consequence once, in a few words, where the owner decides. Keep who gets access, what needs approval and what is deleted. Cut the explanation. "It's legal" protects a line only when you name the law or store rule and have read its current page. Even then it protects the fact, not the wording or the place. Before you cut a line, check whether it is the only place the owner learns something they need to decide. If it is, keep one short line.
13. **Plain mechanics.** British spelling, sentence case, short active sentences. A placeholder reads well with a lowercase agent name at the start of a sentence; if it doesn't, start the sentence another way. Real plurals ("1 agent", never "All 1 agent"). One apostrophe style per file.
14. **No filler.** Groups of three by reflex, "not only… but also", trailing "-ing" commentary, "ensures", "seamless", "simply", em dashes, a colon headline before every sentence, "whatever these switches say".

When a string is right, say Keep. Most short labels are.

## Severity

- **Reject.** False in some state it shows in; drops a fact rule 12 keeps; is kept as legal with no law or store rule named; or doesn't sound like a person wrote it (rules 1 to 8, or 14). Must change before merge.
- **Rewrite.** Clumsy or off-pattern (rules 9, 10, 11, 13). Change before merge unless the author says why not.
- **Nit.** A better word. Never gates.

## Report

```
## app-copy: 12 strings, 2 Reject, 1 Rewrite, 9 Keep

| Key | Screen | Before | After | Verdict | Rule |
| --- | --- | --- | --- | --- | --- |
| `custom_overruled_read_only` | Customise, banner | Read only: beta can't act. beta can't send, tap or type, so these switches do nothing yet. They apply once you choose a mode that acts. | In Read only, beta can't act, so these settings don't apply. | Reject | 2, 6, 7 |
| `notify_burst_title` with `Outbound.WEBHOOKS.noun` | Burst notification | beta has sent 6 these triggers in 5 minutes | beta has sent 6 trigger events in 5 minutes | Reject | 11 |
| `pause_all_agents_one` | Pause sheet | 1 agent | 1 agent | Keep | |

Seen in place: Customise on emulator-5554 at 448 dp, light; `shots/customise-read-only-after.png`.
Folds opened: Learn more on Customise; `shots/customise-learn-more-open-after.png`.
Not seen: the burst notification (needs six sends in five minutes); checked with the string test only.
```

Show the before and after as the owner reads them, with placeholders filled by a real-looking agent name ("beta", "Claude"). Say which strings were seen on a screen and which weren't.
