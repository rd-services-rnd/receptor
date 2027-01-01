# Receptor

Receptor lets the AI app you already use, such as Claude or ChatGPT, use your phone.

You install Receptor on your Android phone or iPhone and connect it to your AI app. Then you can ask things in a normal chat that only your phone can answer:

- "I saved a screenshot of the concert dates. Which night am I free?" The AI finds the screenshot, reads it and checks your calendar.
- "Did I walk more this week than last week?" It reads your step history from Health Connect or Apple Health.

You choose what the AI can see. A new connection can read what you've shared, without asking each time. It can't change anything until you say so on the phone.

Receptor isn't an AI itself, and there's no chat in it. It's the part in between.

## New to some of this?

You don't need to know how any of this works to use Receptor, but these words come up a lot.

| Word | What it means here | Read more |
| --- | --- | --- |
| MCP | Model Context Protocol, a shared way for AI apps to use outside tools. Receptor is an "MCP server": the AI app connects to it and asks it to do things. | [What is MCP?](https://modelcontextprotocol.io/docs/getting-started/intro) |
| Agent | An AI app that you've connected to your phone. Each one has its own permissions. | |
| APK | The file an Android app is installed from. | [Installing apps safely](https://support.google.com/googleplay/answer/2812853) |

## What you need

- An Android phone with Android 14 or later and a fingerprint set up, or an iPhone with iOS 26 or later and Face ID or Touch ID.
- An AI app that can connect to a custom MCP server. Claude, ChatGPT on the web and Claude Code all can.

Anyone can download the Android app from [receptor.sh/install](https://receptor.sh/install). The iPhone app is only for people we've invited while we test it, and there's no waiting list to join. If you're comfortable building Android or iPhone apps, you can also [build either one from this repository](docs/building.md). The setup guides are at [docs.receptor.sh](https://docs.receptor.sh).

The two phones don't do exactly the same things:

| | Android | iPhone |
| --- | --- | --- |
| Photos and files you choose, contacts, calendar, location | Yes | Yes |
| Health | Health Connect | Apple Health |
| Read notifications | Yes | No |
| Reminders and Apple Shortcuts | No | Yes |
| Take photos | Yes | Yes, once you approve a camera session |
| Make calls | Yes | No |

That's everything the main app does. If it's all you need, you can stop there.

### Modules: extra apps for Android

Some jobs need more access to your phone, so each one is a separate app called a module. Without the module, Receptor has no way to do that job. iPhones don't have modules.

| Module | What it adds |
| --- | --- |
| Texts | Read and send text messages. "Where do I pick up my parcel?" becomes a question the AI can answer. |
| Screen | See what's on the screen, tap and type in other apps |
| PIN Unlock | Unlock the phone with a PIN you've saved. It works with Screen. |
| Code | Run scripts, which are small programs the AI writes |
| Places | Notice when you arrive somewhere or leave ([source only](docs/building.md#android)) |

You approve each module in Receptor with your fingerprint before it does anything. [Modules](docs/modules.md) explains how they work.

## Is it safe?

Giving an AI access to a phone can go wrong, so you decide how far each one can go. You do that by choosing a mode, which is a preset for what the AI can do and when it has to ask you. A new AI starts in Read only. Giving it more access needs your fingerprint or face, so it can't do that itself.

### Modes on both phones

| Mode | What the AI can do |
| --- | --- |
| Read only | Read what you've shared, without asking each time. It can't change anything. |
| Ask me first | Read or change things with your approval. You approve a camera session once. |
| Careful | Read without asking. Before a change, an iPhone always asks you. On Android it can take photos without asking if you share the camera. Android asks before a text, call, reply or shared file goes out, and before it changes a contact or calendar event, but not before smaller things such as pausing music. |

An iPhone has only these three modes. It has no modules or risk level. In Careful and Ask me first, you approve changes with Face ID or Touch ID.

### More modes on Android

These are for people who use modules. Trusted and Autopilot need the Code module, and Full access needs Code and Screen.

| Mode | What the AI can do |
| --- | --- |
| Trusted | Run scripts offline and, with Screen, use any app you haven't hidden. Once it has read another person's words, such as an email, it asks before it sends anything or changes a contact or calendar event. |
| Autopilot | Work without asking, texts included. Scripts can reach sites you allow. |
| Full access | Work without asking, use the sensitive abilities you've switched on, and run scripts that can reach any site. |
| Custom | Only what you switch on, up to everything Full access can do. Giving it more needs your fingerprint. |

### Risk level on Android

Receptor rates your whole setup as Standard, Raised, High, Severe or Highest. The riskiest thing you've turned on sets the level. For example:

- **Standard:** every AI is in Read only, Ask me first or Careful.
- **Raised:** an AI is in Trusted.
- **High:** an AI is in Autopilot or Full access, or can fill in password fields.
- **Severe:** an AI can change Android's settings.
- **Highest:** an AI can use the camera or unlock the phone.

When something raises the level, the Home screen tells you what it is, and one button moves any AI with more access than Careful down to Careful. [Safety and privacy](docs/safety.md#risk-level) has the full list.

If you install Screen, hide the apps it must stay out of. No app is hidden until you choose it, so hide your banking, wallet and password apps first. One-time codes are hidden by default, but Receptor can miss unusual formats. You can let an agent in Full access read codes or hidden apps, with your fingerprint.

### What stays in your control

**You can see what happened.** Activity on your phone lists what each AI read, changed or sent through the main app, on Android or iPhone. Modules make Receptor more powerful, and some of what they do happens where Receptor can't see it. [What Activity shows](docs/safety.md#what-activity-shows) lists the exceptions.

**You can stop it.** Pause everything from the phone, or from our website if you connect through our server. You can only turn it back on from the phone.

**If someone gets into your AI account,** they can only do what you've let that AI do. Keeping each AI in a mode you're comfortable with is up to you.

**An AI can be tricked.** A message or web page can contain instructions aimed at the AI rather than at you. This is called [prompt injection](https://genai.owasp.org/llmrisk/llm01-prompt-injection/), and nobody has a complete fix for it. Receptor limits the damage with modes and approvals, so start with Read only and raise it when you have a reason.

### Where your data goes

What the AI reads goes to the company behind your AI app, in the same way as anything you type into the chat.

The simplest way to connect goes through our server, which runs on Cloudflare. We don't keep what your AI asks or what your phone answers. The connection is encrypted on the way in and on the way out, but not end to end. So you're trusting us, and Cloudflare, not to read what passes through, and us not to send requests in your AI's place. Connecting a new AI, or giving an AI more access, can only be done on your phone.

**For the most privacy, run it yourself.** On Android, we strongly encourage you to skip our server. If your AI app runs on your own computer, you can use [Tailscale](https://tailscale.com/docs/concepts/what-is-tailscale), a private network between your own devices. If it runs in the cloud, you can fork this repository and [run your own copy of our server](docs/self-hosted-relay.md) on Cloudflare. We couldn't read your requests then, though Cloudflare still could. The company behind your AI app still gets what it reads. We've written [a prompt you can give an AI](docs/self-hosted-relay.md#ask-an-ai-to-set-it-up) to set it up for you.

An iPhone can't do this yet. iPhones put apps to sleep, and Apple only lets an app's own developer wake it, so our server has to do that. We're working on a solution.

Nobody outside the project has audited Receptor yet. If you want to check something for yourself, start with [how Receptor is built](docs/architecture.md). [Safety and privacy](docs/safety.md) has the details, including the gaps we know about. Please [report security problems privately](SECURITY.md).

## Do I need to pay?

No. The free plan has room for everyday use: 500 requests a day and 1 GB a month, with the web dashboard included. Paid plans with higher limits are planned. On Android, connecting without our server has no limits from us and doesn't need an account.

## How it works

```mermaid
flowchart LR
    ai["Your AI app"] -->|"asks"| relay["Our server"]
    relay -->|"passes it on"| phone["Receptor on your phone"]
    phone -->|"may need your OK"| you["You"]
    phone --> data["Calendar, photos, files..."]
```

You type a normal question. Behind the scenes, the AI app sends your phone a short typed command, the way programmers use a [command line](https://developer.mozilla.org/en-US/docs/Learn_web_development/Getting_started/Environment_setup/Command_line). To catch up on your notifications on Android, for example, it sends this:

```sh
receptor notif list
```

Receptor checks that this AI may read your notifications, asks you if its mode says so, and sends the answer back. You never have to type these yourself. [How Receptor is built](docs/architecture.md) explains the rest.

## Working on Receptor

| Folder | What's in it |
| --- | --- |
| [`apps/android`](apps/android) | The Android app and its modules (Kotlin, with a small Go program) |
| [`apps/ios`](apps/ios) | The iPhone app (Swift) |
| [`services/relay`](services/relay) | The server that passes requests to phones, and the web dashboard (TypeScript on [Cloudflare Workers](https://developers.cloudflare.com/workers/)) |
| [`protocol`](protocol) | What the apps and the server must agree on, as JSON files |
| [`site`](site) | The receptor.sh website and its guides |
| [`docs`](docs/README.md) | Everything else worth reading |

## Contributing

Bug reports, fixes and questions are welcome.

- Read [CONTRIBUTING.md](CONTRIBUTING.md) before you open a pull request.
- [Building Receptor](docs/building.md) gets you set up, and [How Receptor is built](docs/architecture.md) explains the design.

Receptor fully welcomes agentic software engineering. Use whichever coding agent you like. [AGENTS.md](AGENTS.md) gives it the project's rules, and most folders have their own for the code inside. The same rules, tests and review apply however a change was written.

## Licence

Everything we wrote here is under the [MIT licence](LICENSE): the apps, the server, the tools and the docs. You can use it, change it and share it, as long as you keep the licence text with it. Receptor also includes [other people's open-source work](THIRD_PARTY_NOTICES.md), which keeps its own licences.

## Name and logo

You're welcome to fork Receptor. The licence covers the code, not the Receptor name or logo, so please give a fork you publish its own name and icon. [TRADEMARK.md](TRADEMARK.md) has the details.
