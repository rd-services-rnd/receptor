# Checking a string in place

A string is judged where the owner meets it: on its screen, at the phone's width, with the title above it and the rows beside it. A table cell hides most of what goes wrong.

## Get it on a screen

- **Device.** An emulator or simulator, so no real messages or contacts end up in a screenshot.
- **Width.** Use a large phone, about 448 dp wide (for example 1344 × 2992 px at 480 dpi). Check light mode; check dark mode too for a banner or card, where colour carries meaning.
- **Screenshot.** On Android, `adb exec-out screencap -p > shot.png`. On iPhone, `xcrun simctl io booted screenshot shot.png`. Receptor's request and approval screens are secure windows and come out black: take those from the emulator console instead (`adb emu screenrecord screenshot <dir>`).
- **A string that isn't merged yet.** Build and install a debug APK with the new text, as [Building](../../../../docs/building.md) describes.
- **Folds.** Open every fold on the screen, such as Learn more or Privacy, and take a second picture with it open. A closed fold hides the longest and oldest lines.
- **State.** Use a test agent with a lowercase name such as `beta`, signed in over the local port. Set the mode or switches that make the string show. Don't grant anything on the emulator that the string doesn't need.

## What to look at

1. **Length.** A row subtitle fits in two lines. A banner, card reason or sheet line fits in two or three. An open fold holds three short sentences at most. More than that is a manual (rule 5).
2. **Breaks.** Nothing is cut off or ends in "…". No line ends on a dangling "a" or "the", and the last line isn't one short word if a small rewording avoids it.
3. **Arguments.** Read it with the real fill: a lowercase agent name at the start of a sentence, a long app name, a count of 0, 1 and many. "beta can't…" at the start of a sentence looks broken; "In Read only, beta can't…" doesn't.
4. **Neighbours.** Read the title, then the string, then the siblings, then the button, as the owner would. Cut anything the title or the button already says. A new reason or row has the same shape as the ones beside it.
5. **Font scale.** For text in a fixed-height row or a button, check at 1.3× (`adb shell settings put system font_scale 1.3`, then back to 1.0).
6. **Read it aloud.** If it sounds like a person telling a friend what the switch does, it passes. If it sounds like documentation, it doesn't.

## What to hand over

Save each pair as `<screen>-<state>-before.png` and `-after.png`. Crop nothing: the owner judges the string with its screen. Say in the report which strings were seen and which were checked only by a string test, and why (for example, a notification that needs six sends in five minutes).
