# Safety and privacy

This page explains what a connected AI can do on your phone, who can see what it reads, and what Receptor can't protect you from. Receptor calls each connected AI app an *agent*, so this page does too.

## Nothing happens until you allow it

Four separate things have to line up before an agent can use part of your phone:

1. Your phone lets Receptor use it. This is the normal Android or iOS permission.
2. You turn that ability on in Receptor.
3. You share it with that agent.
4. The agent's mode allows what it's trying to do.

If an agent asks for something that isn't allowed, Receptor refuses and tells it why.

## Modes

Every agent has a mode, and new ones start in Read only. If you're not sure, stay there. Moving an agent to a mode that allows more needs your fingerprint or face.

| Mode | What the agent can do | Risk level on Android |
| --- | --- | --- |
| Read only | Read what you've shared, without asking you each time. It can't change anything. | Standard |
| Ask me first | Read or change things with your approval. You approve a camera session once. | Standard |
| Careful | Make changes. On Android it asks before it sends a text, makes a call, replies to a notification, shares a file or changes a contact or event. On iPhone it asks before every change, such as adding a calendar event or running a shortcut. | Standard |
| Trusted (Android) | Run scripts that can't reach the internet and, with the Screen module, use any app you haven't hidden. After it reads something another person wrote, it asks before it sends anything or changes a contact or event. | Raised |
| Autopilot (Android) | Work without asking, texts included. Its scripts can reach the websites you allow. | High |
| Full access (Android) | Work without asking, use the sensitive abilities you've switched on, and run scripts that can reach any website. | High or above |

Trusted and Autopilot need the Code module. Full access needs both Code and Screen.

On iPhone, both Careful and Ask me first let an agent ask for changes. You confirm them with Face ID or Touch ID.

On iPhone, you approve a camera session. On Android, Ask me first asks once too. Careful can use the camera without asking if you share it. The same agent can take photos with either camera and view those photos. Each photo has a three-second countdown. Tap Done to cancel the countdown and close the camera. It also closes when you leave Receptor or go five minutes without a photo.

Custom has a switch for each thing the modes decide, up to everything Full access can do. Turning one on needs your fingerprint when it gives the agent more.

A few Android abilities have their own switch because a mistake would hurt more. They include reading one-time codes, typing in password fields, unlocking the phone with your PIN and using Receptor's own screens. Each needs your fingerprint to turn on. Only an agent in Full access, or a Custom agent you gave that ability to, can use it. The camera has its own switch too.

## Risk level

On Android, Receptor works out one risk level for the whole phone. The riskiest thing you've turned on sets it.

| Level | What it means |
| --- | --- |
| Standard | Receptor's defaults. |
| Raised | Agents run their own scripts, work in more apps, or send some things without asking. |
| High | Agents can see or use one-time codes or passwords, or send things without asking whatever they've read. |
| Severe | Agents can change the phone's settings, or enter a PIN you saved to open a locked app. |
| Highest | Agents can unlock the phone, use the camera, use apps you've hidden, or use Receptor's own screens. |

When something raises the level, Receptor's Home screen names it. If any agent has more access than Careful allows, Back to Careful lowers them all at once. Sensitive switches stay on until you turn them off yourself.

The level rates what agents are allowed to do. It says nothing about how private your data is: even at Standard, an agent can read whatever you've shared. An iPhone doesn't have a risk level, because it doesn't have the modes or abilities that would raise it.

## What an agent can't do

There's no command for an agent to change its mode or any other Receptor setting, approve its own request, edit Activity or undo a pause. Agents read only the photos, folders and files you picked, unless you install the Code module. There's no command for deleting your photos or files, though an agent that can use your screen could delete something by tapping in another app.

On Android, an agent that can tap the screen could try to do those things by hand, so the Screen module won't touch Receptor's own screens or requests. Two sensitive switches remove that protection for the agents you give those abilities to. One lets it use Receptor's own screens. The other lets it answer its own requests. Both are off until you turn them on, and there's rarely a good reason to. Even then, anything that asks for your fingerprint still needs your finger.

## What Activity shows

Activity lists what each agent asked for and whether it worked. If the agent sends a text, makes a call, deletes a contact or shares a file through Receptor, you'll see that it did.

With only the main app, that covers everything an agent reads, changes or sends through Receptor. It can't cover what happens after Receptor hands the job to something else:

- **Another app (Screen module).** Activity shows the taps, not what the app did because of them.
- **A script (Code module).** Activity shows the command that started it, not what the script did or sent.
- **A shortcut (iPhone).** Activity shows which shortcut was opened, not the steps inside it. Agents can only open the ones you've shared.

The iPhone app also leaves out small checks that worked, such as an agent asking for Receptor's status or cancelling a file link it made. Android lists those too.

## Who can see what the agent reads

The company behind your AI app always can, because the answer goes into your chat. Who else can depends on how you connect.

| Connection | Can we read it? | Can Cloudflare read it? |
| --- | --- | --- |
| Our server (the usual way, and the only way on iPhone) | Yes | Yes |
| Tailscale (Android) | No | No |
| Your own web address (Android) | No | Only if you use Cloudflare for it. Whoever handles HTTPS for the address can. |
| Your own copy of our server (Android) | No | Yes, because it runs on Cloudflare |

Our server is the easy option because it works with AI apps that run in the cloud, and nothing needs setting up on your network. Traffic is encrypted between your AI app and Cloudflare, and between Cloudflare and your phone, but not end to end. We don't log or store requests or replies. You're trusting us and Cloudflare not to read them as they pass, and us not to send requests as an agent you've connected. Even then, the limits you gave that agent would still apply. Connecting a new agent, giving one more access and undoing a pause can only happen on the phone.

## Photo search

An agent can search the photos it can already see, by subject or by the words in a photo. It can also make a contact sheet of numbered thumbnails so it only needs to open the photos that matter.

Searching by subject and searching by text are both off by default. You turn each one on in Receptor with your fingerprint or Face ID. Turning a search off deletes what it saved. If that can't happen straight away, Receptor stops using the saved data and tries again.

On Android, Google's ML Kit looks through the photos you picked and photos in folders you shared. It needs Google Play services, which downloads each model only when you turn that search on. Your photos and the results stay on your phone. ML Kit sends Google technical details, such as your phone model, IDs for this phone and this installation, how it's used and how fast it runs. After you turn both searches off, it may still send details it had already collected.

On iPhone, Apple's Vision does the work on the phone, without sending your photos to Apple or Receptor. To read text in photos kept in iCloud, Receptor downloads them to your iPhone in the background, over Wi-Fi while it charges.

## Is Read only safe?

Read only stops an agent from changing anything on your phone. It doesn't keep what it reads private. Whatever you've shared goes to the company behind your AI app, and an AI app with other tools, such as web search or email, could pass it on through those. Share only what you're happy for that app to know.

That includes other people's information. Think twice before connecting a phone with work email, client details or patient details on it, and ask your employer first.

## What Receptor can't protect you from

**An agent that gets tricked.** A text, an email or a web page can carry instructions meant for the AI. The industry calls this [prompt injection](https://genai.owasp.org/llmrisk/llm01-prompt-injection/). The risk is highest when an agent can read private things, read strangers' words and send things out, all at the same time. Simon Willison [explains why](https://simonwillison.net/2025/Jun/16/the-lethal-trifecta/). In Ask me first, Careful and Trusted, an agent that has just read someone else's words has to ask you before it sends anything or changes a contact or event. The request shows that it has read someone else's words. Once you approve one, that covers everything it has read so far, and Receptor asks again after it reads something new. Autopilot and Full access skip that check. It covers what an agent does through Receptor itself. For taps in other apps, you choose app by app whether Receptor asks. Modes and approvals reduce the damage. They don't make an agent impossible to trick.

**Taps inside an app you allowed.** With the Screen module, an agent works other apps the way a finger does. A tap can send, buy or delete something, and Receptor can't always tell what a button does. Hide the apps you don't want touched.

**Scripts with internet access.** In Autopilot and Full access, a script can send out data that the agent already has. Receptor records the command that started the script. It doesn't record or check what the script sends.

**Codes it doesn't recognise.** One-time codes are hidden by default, but Receptor can miss unusual formats. It looks for words such as "code" or "login" shown together with a number, so a number sent on its own can get through.

**Someone getting into your AI account.** They can only do what you've let that agent do, so keep each one in a mode you're comfortable with. If it happens, pause or disconnect the agent, then secure the account. Two-step sign-in makes it much less likely.

**A phone that's already compromised.** Receptor relies on Android and iOS keeping apps apart. If the phone has been rooted, jailbroken or infected, that no longer holds.

## If something looks wrong

Pause Receptor first. On Android there's a tile in Quick Settings, which works from the lock screen. On iPhone, use the pause control or open the app. If you use a Receptor address, the web dashboard can pause it too. Then open Activity to see what happened, and disconnect the agent if you don't trust it.

If you think you've found a weakness in Receptor itself, please [tell us privately](../SECURITY.md).
