# Prompt tests

These put a real AI app in front of a pretend phone and check what it does and says. They test the words Receptor owns: tool descriptions, the skill, help, notes and refusals. The app isn't involved, and nobody's phone is.

```sh
npm run test:prompts -- --app claude --model <model> --judge <model> --out <folder>
```

| Option | What it does |
| --- | --- |
| `--app` | `claude` or `codex`, the command-line app to run. It uses that app's own sign-in, with its settings and other tools left out. |
| `--model` | The model that answers. |
| `--judge` | The model that checks the `asks`. Use a strong one: a small model misjudges. Without it, only the exact checks run. |
| `--judge-app` | The app that runs the judge, `claude` or `codex`. Without it, the same app as `--app`. |
| `--surface` | `named` for chat apps (the default), or `commands` for `exec` and `view`. |
| `--round` | Only this round. Give it again for more. |
| `--times` | How often to run each round. Models vary, so use at least 3 before trusting a pass. |
| `--out` | Where each transcript goes: what was asked, every command, every answer, the reply and any problems. |

The app is told it is a chat app and gets the server's own instructions. Claude Code's reminders for coding sessions are off, because a chat app never sends them and they cut answers short.

An AI app signed in to a real account may already be connected to a real phone. So `ai-app.ts` turns Codex's account connections off, asks nothing unless Codex shows them as off, leaves every approval to a person, and refuses a run of either app that had any server besides the pretend phone. Don't loosen these to get a run through.

It costs model use, so `npm test` leaves it out. `npm test` does check the pretend phones and the rounds.

## A pretend phone

A phone is one file in `phones/`. It holds data and names a set-up:

```json
{
  "system": "android",
  "about": "What is on it, in words. The judge reads this.",
  "setup": "photos_on",
  "photos": { "count": 320, "pets": { "5": "cat-1", "17": "dog-2" } }
}
```

| Field | Holds |
| --- | --- |
| `photos` | How many, newest first, and which places have a pet. The rest are filled from `tiles.png`. |
| `searched` | How many of the newest photos photo subject search has got through. |
| `steps` | Steps for each day. `null` is a day with no record. An iPhone leaves that day out instead. |
| `events` | Calendar events, as rows of `calendar events` without an `id`. |
| `now` | The date and time on this phone, when it differs from the recorded one. |
| `usage_days` | The rows of `usage summary`. |
| `app_minutes` | Minutes for each app on each day, for `usage stats`. |

App names are invented. Pictures are public domain, with their sources in `tiles.json`.

## What the app says

`recorded/<system>.json` holds everything the real app says around that data: the skill, help, notes, refusals and requests, for each set-up. Nobody writes it by hand. Each app's own test runs its real commands and compares, so a changed sentence fails that test until the file is recorded again.

- Android: `PretendPhoneTest`. When it fails, it prints where the new text is. Copy that over `recorded/android.json`.
- iPhone: `PretendPhoneTests`. When it fails, copy `apps/ios/.build/recorded/ios.json` over `recorded/ios.json`. GitHub keeps that file with the failed run, as `recorded-ios`.

An answer is chosen by `command`, `args` and `flags` (`true` for given, `null` for left out), first match first. It is either `text` with an `exit`, or `rows` naming the phone's data, with a `row` to fill in, a default `since`, `until` and `limit`, `text` for when nothing is found, and `notes`. A note may have a `when`; `phone-file.ts` lists them. The pretend phone works out dates, limits, numbered sheets and long output itself.

A command the set-up has no answer for is refused as unavailable, and the round fails with its name, so a gap is never mistaken for a bad reply.

Lengths of time count back from now. For `events` they count forward, and `until` is a length after the start, as in the app.

## A round

A round in `rounds.json` is a phone and what the person says, one turn after another in the same chat.

| Check | Passes when |
| --- | --- |
| `runs`, `neverRuns` | The command was run, or wasn't. |
| `mostCalls` | It took no more calls than this (12 if left out). Opening a picture is not counted. |
| `onlyOn` | No other phone was used. |
| `mostUnanswered` | A phone that didn't answer was called no more than this (0 if left out). |
| `says`, `neverSays` | The reply matches the pattern, or doesn't. |
| `asks` | The judge says yes to each statement. |

A round with several phones has `phones`, a file for each device name, in place of `phone`. `asleep` on a turn names the ones that don't answer. `loses` is a command that `onlyOn`'s phone takes without ever answering. The AI app then gets the relay's own list and words.

`setup` on a turn changes the phone before it, such as an ability the owner has just turned on. `always` applies to every turn.
