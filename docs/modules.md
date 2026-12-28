# Modules

A module is an optional Android app that gives Receptor something the main app can't do by itself.

| Module | What it adds |
| --- | --- |
| Screen | See what's on the screen, tap and type |
| PIN Unlock | Enter a PIN you've saved, with the Screen module |
| Texts | Read and send text messages |
| Places | Notice when you arrive at or leave a place, and keep location history ([source only](building.md#android)) |
| Code | Run scripts. This is Receptor Code plus eight sandbox apps. |

## Why they're separate

The main app shouldn't hold a permission that most people don't need. If you never install Texts, no part of Receptor can read your messages. Google Play also restricts some of these permissions, so keeping them out lets the same main app be used everywhere.

## How one gets turned on

Installing a module does nothing on its own. Receptor finds it and lists it under **Settings → Modules**. When you open it there, Receptor shows what the module says it can do, which Android permissions it has and whether it can use the internet. You approve that with your fingerprint.

From then on:

- Receptor remembers who signed the module. If a different developer's version turns up under the same name, it's switched off.
- If an update asks for more than you approved, or changes the module's settings, Receptor asks you to approve it. Until you do, the new part doesn't work, and sometimes the whole module stays off.
- You can switch a module off or uninstall it at any time.

## What a module can and can't see

Receptor asks a module to do one job at a time, and the module sends back the result. Screen, Texts and Places can also report events, such as a new text. Scripts in Code can use `receptor` commands, and Receptor checks each one as if the AI had sent it directly. A module gets what it needs for the job, such as "tap this button in this app", and isn't told about your other apps or conversations. The same mode, approval and Activity rules apply as for everything else, and Receptor treats what comes back as untrusted text.

There's a limit to that protection. A module is still an Android app, and it can use the permissions Android gives it without asking Receptor. Activity only shows what Receptor asked it to do. Only install modules from someone you trust.

## Writing one

The [module contract](module-spec.md) and [`protocol/modules.json`](../protocol/modules.json) describe every call. Our own modules use the same interface, and their code is in [`apps/android/modules`](../apps/android/modules).

Anyone can write a module and publish it, and you don't need to ask us. Give it its own name, icon and app ID, and sign it with your own key. You can call it "Receptor-compatible" or say it's "for Receptor", as long as people can tell that it's yours and that we haven't checked it. [Name and logo](../TRADEMARK.md) has the details. The person who installs it approves it with their fingerprint, the same as one of ours.

A module does one of the jobs in the table at the top of this page. It can't add new commands yet. What works today depends on the job:

| Job | Can your module do it? |
| --- | --- |
| Screen, Texts | Yes |
| PIN Unlock | Only with a Screen module that accepts yours. Our Screen module takes PINs only from our PIN Unlock. |
| Places, Code | Not yet. Receptor accepts only our own apps for these. |

The easiest start is a copy of this repository, because our modules share code with the main app and build alongside it. If you start from one of ours, change how it checks who is calling. Ours answer only a copy of Receptor signed with the same key as they are. Yours needs to check for the [certificate of the Receptor build](install.md) it's made for. The built-in guides that tell an AI how to use a module also come only from ours for now.

A fork of Receptor can support the same modules. Each module decides which apps it answers, so its developer has to add your fork's app ID and certificate before it will work there. [If you publish a fork](building.md#if-you-publish-a-fork) has more.
