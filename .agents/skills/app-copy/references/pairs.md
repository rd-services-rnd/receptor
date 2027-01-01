# Before and after

Every pair here is a real string from Receptor. The strings on the right are better versions of the ones on the left. Use them to calibrate. The aim is the wording of a polished consumer app: short labels, one-line explanations, and details one tap away.

## Address screen examples

| Before | After |
| --- | --- |
| One address for every agent, linked to your Receptor account. | Cut the description. The address title is enough. |
| Receptor and Cloudflare could read requests and replies. We could act as an agent you've connected, within what you allowed it. | Requests from your AI agent or app, and the results, pass through Receptor's servers. We don't store the results. Our [Privacy Policy](https://receptor.sh/privacy) lists the limited information we do keep, such as what your dashboard shows. |

The second row sits in a fold called Privacy on the sign-in page. It says what happens, not what could happen, and the policy holds the rest.

## Rejected, with the rewrite

| Rejected | Why | Rewrite |
| --- | --- | --- |
| Read only: beta can't act. beta can't send, tap or type, so these switches do nothing yet. They apply once you choose a mode that acts. | Headline then body say the same thing; agent named twice; explains the switches' mechanics (2, 7); tells the owner which mode to pick (6) | In Read only, beta can't act, so these settings don't apply. |
| Ask me first: beta asks before every step. Every step asks you, whatever these switches say. They apply once you choose another mode. | Says the same thing three times (7); "whatever these switches say" (14); a direction (6) | In Ask me first, beta asks before every step, so these settings don't apply. |
| beta uses the risky abilities you turned on. Full access keeps this. Choose another mode to stop it. | "Full access keeps this" is self-talk (2); a direction (6) | In Full access, beta can also use the risky abilities you've turned on. |
| beta types in messaging apps without asking, even after reading | "types" is the code's word (9); "even after reading" dangles (8); longer than every sibling (10) | beta never asks before messaging in apps |
| beta types in messaging apps without asking | "types" (9); doesn't match its siblings (10) | beta messages in apps without asking |
| Install Receptor Link: a small app agents connect through. It runs no agent's code. | Self-talk (2); answers an unasked worry (3) | Receptor Code: Lets agents reach this phone |
| The code runs in a sandbox: a small, separate app with its own files and no internet. | How it works inside (1) | Runs code in an isolated offline workspace, separate from other agents. |
| A mode never switches anything on for the phone. | Defensive negative (3) | (cut) |
| 38 files, 14 MB. They can't be got back. This keeps: Activity from Claude… | Defensive phrasing and a list of what stays (3, 4) | 14 MB permanently deleted |
| Moving up needs your fingerprint. Moving down doesn't. A mode changes nothing under This phone. | Manual (5); defensive (3) | (cut; the fingerprint icon on the row says it) |
| Can look, can't touch. Can't run code. | Cute, then a second fragment (14) | Can read shared data, can't make changes |

## Removed in the copy pass, with what shipped

| Before | Shipped | Rule |
| --- | --- | --- |
| Agents are asked to try later, until it resets. Nothing on this phone is switched off. | Agents will be asked to try again after it resets. | 3 |
| Receptor's own commands will be able to text or call %1$s. | Agents will be able to text or call %1$s. | 2 |
| Turning a switch off needs your fingerprint. Agents can't see this screen and can't change it. | Turning one off needs your fingerprint. | 3 |
| No answer was given, so nothing was done. %1$s has been told you didn't answer. | Timed out, so nothing was done. %1$s was told. | 5 |
| Any agent that can act will be able to text anyone in People without asking you first. Each text is recorded, and you are told after. | Agents will text people in People without asking. You'll get a notification after. | 4, 5 |
| This request is approved too, and the mode becomes Custom. You can turn asking back on under Abilities, Asking. | This also approves the request. Turn asking back on in Abilities, Asking. | 5 |
| Choose ahead of time where agents can work, which apps they never see, and which apps' PINs Receptor may type. | (cut: it repeated the screen's title) | 7 |
| Approve it here, or don't connect. | Tap to approve or decline. | 3 |
| Took %1$s off the list | Removed %1$s from allowed apps | 9 |
| Read the event journal | Read recent phone events | 9 |
| Couldn't ask for your fingerprint: the signing key isn't available. Check a fingerprint is set up. | Couldn't use your fingerprint. Check one is set up in your phone's settings. | 9 |
| %s ran its own program, so Receptor can't tell what it read | %s may have read content from others with its own program | 1, 2 |
| The log is whole: %1$s entries. | No problems found. | 1, 11 |
| All 1 agent | 1 agent | 13 |
| Let agents work in any app? (fingerprint prompt for one agent) | Let beta work in any app? | 9 |
| the owner said no on the phone. | You said no. | 9 |
| When · when a text arrives | a text arrives | 7 |
| Ran a job: 2 steps · 0 s · all done | (each step on its own line, or "Ran a job: 31 steps in Clock") | 1 |

## The fact stays, the wording goes

Rule 12 keeps a fact the owner needs to decide. It doesn't keep the paragraph around it:

| Too long | Dropped the fact | Right |
| --- | --- | --- |
| Code can send data anywhere. Transfers from code don't ask first or appear in Activity. | Turns on internet | Code will be able to use any website without asking you. |
| After it reads other people's words, you're asked before it sends, or changes contacts and events, through Receptor. Each app has its own settings for taps and typing. | (cut) | Taps and typing follow each app's own settings. |
| Receptor can't confirm this app comes from the same developer as before. | This app was updated. | This app may be from a different developer. |
| This ends access through your Receptor address. Direct connections can still work. | Your phones will be unlinked. | Apps connected another way stay connected. Disconnect those in Receptor. |

## Kept as they are

Short, true, in the owner's words. Most labels look like this:

- Stop asking beta about texts?
- Stop asking after beta reads content from others?
- This stops beta's running programs. Its files move to its new sandbox.
- Set up beta's sandbox / Connect
- Receptor is up to date. Last checked at 09:12 on 3 Nov.
- Asks you before every step
- Uses allowed apps and asks before sending
