# Several phones, one connection

You can connect an AI app to more than one phone in a single sign-in. The AI then says which phone it means each time, for example "copy the boarding pass from my work phone to my personal phone". Each phone still makes its own decisions and asks for its own approvals.

This page describes how that works inside the relay, for people changing it. Here, a *set* is one AI app's connection and the phones it can reach.

Every relay sign-in creates a set. All plans use existing account limits. The Worker requires the AgentSetDO binding and a separate private `DEVICE_SET_KEY`. An absent or invalid key disables relay sign-in. Old phone grants receive Reconnect. Direct phone access is unchanged.

## Consent and credentials

Owners tick phones on one checklist. A capable phone starts a set even when selected alone. Every set uses the same relay tools, including when a phone joins or leaves. Unsupported phones stay visible and cannot be selected. Multiple approvals follow list order. Only online phones with set support can be selected together. The relay seals the selection with the sign-in and accepts only the next selected phone. Check account ownership and support on each phone. A phone that has yet to announce support shows `update_needed` and cannot join. The relay acts as OAuth client for one phone at a time. The owner opens Connect an agent on older capable phones, sees the phone's page, chooses a mode and confirms with a fingerprint. Finish is available after the first approval. Only approved devices join.

Bind the outer code to the client, redirect, resource and PKCE challenge. The relay redeems the individual codes and issues one access and refresh token pair for the set. Each phone still verifies its own token, restricted to the gateway resource. Direct HTTP must reject it, even with forged forwarding headers. The phone that acts enforces its own mode, approvals, sandbox and Activity. A phone never speaks for the relay's sign-in: the relay removes `WWW-Authenticate` and `Location` from a phone's answer to a call, and answers a redirect as an unavailable device.

One `AgentSetDO` per app and account stores membership, handles, cross-device reads and the app's sign-ins. Each sign-in has its own refresh state, phone list and sealed phone tokens. A random key carried only in that sign-in's sealed credentials protects its copy of the phone tokens. A Worker secret protects the outer credentials. Never persist the opening key alongside the ciphertext. The running relay can read traffic and a stolen set credential reaches several phones. Disclose this and the stored metadata before enabling sets.

Each sign-in has one set refresh token family. Reuse of a valid spent refresh token revokes that family immediately, including outstanding access tokens and pending device additions. The owner must sign in again. Other sign-ins stay active, including those of the same app. [Several sign-ins](#several-sign-ins) lists the rules for several sign-ins in one entry.

On issue and refresh, the phone includes its connection reference only in a device-set token reply. Keep the reference with the member, separate from its tokens. Removing a member cuts relay access immediately. Send a signed revoke for that connection and keep it pending until the phone confirms it on this connection or a later reconnect. Older phones without a reference lose relay access too. Never infer a target from a display name.

Refresh only the selected device on use. Serialise refresh per member and save the replacement before using it. All sign-ins share the phone's connection, so seal the replacement to every sign-in allowed on that phone: to the caller under its set key and to the others under their public keys. A spent refresh can revoke a connection. An expired or revoked member becomes `signed_out`. Other members remain usable. Deleting the set destroys its sealed tokens.

The signed-in dashboard can list, rename and remove devices and start an addition. Only the new phone can grant access, with a fingerprint. A dashboard session alone cannot unlock the existing credentials. Bind each short-lived addition to the owner, set, original client and selected phone. Consume each sealed step once. Recheck ownership before committing and at dispatch. Removal and sign-out invalidate pending additions. Carry the latest read warning to a new member. A replacement phone never inherits a grant.

On the dashboard, open **Agents** and choose the agent to manage its phones. Only the signed-in owner can change a handle, remove a member or start an addition there. A linked phone can also [add itself](#a-phone-that-adds-itself). Removing the last member deletes the set. When sign-in finishes, the relay seals a P-256 private key with the set key and saves the matching public key. A new approval uses a fresh ephemeral key and the public key to protect that phone's grant. Seal the grant this way to every current sign-in. Only a call with that sign-in's set key can open its copy. On refresh the replacement uses the ordinary set key.

If a new phone replaces the only phone an agent used, and its app says `joinsAgents` when it enrols, the set waits up to 24 hours for a phone (`SetPhase.Waiting`). It keeps the agent's sign-in, which the agent can renew, but holds no phone and reaches none: every call answers "No phone is connected yet". Renewing doesn't extend the wait. Adding a phone, or signing in again from the agent, ends the wait. The owner disconnecting it, a sign-in used twice or the 24 hours passing ends the set. An app without `joinsAgents` ends the set at once.

An app that asks "add or replace" itself opens `/enrol` with `joinsAgents=true`, so the owner isn't asked twice. The page then only links the phone. When the account is full it offers only Replace, and says the replaced phone leaves every connected app. A page opened without it is unchanged. The parameter only chooses what the page shows: the choice the owner sends decides what happens.

A linked phone can read the same list with its own bearer at `GET /v1/phone/agents`: each connected or signed-out agent of its account and that agent's phones, never a phone ID, a token or a grant. It changes nothing and wakes no phone. `mayBeReplaced` only suggests an order: a phone of the same kind that isn't connected and was last seen before this one was added. A sleeping phone can look the same, so the owner always chooses. The [contract](../protocol/phone-agents.json) pins the fields.

### A phone that adds itself

The phone can then add itself, or take another phone's place, without a browser. Only its own bearer starts this, after the owner taps. No agent command, dashboard page or gateway call can.

1. `POST /v1/phone/agents/{id}/addition` saves a question for 5 minutes and returns a ticket and the authorize request for the phone to open itself. Nothing is sent to any phone. A new start ends the phone's earlier ticket. So does signing the app out. The set deletes the question when its time ends.
2. The owner approves on the phone, which checks the request as it checks any other. There is no number to match, because nothing arrived from outside. Only the phone knows that, so no frame, header or reply can say it.
3. `POST …/addition/finish` sends the ticket and the phone's answer. The relay collects the grant over the phone's own socket, as it does after a browser approval, seals it and saves the phone. A phone that is new to the set serves each complete sign-in. A signed-out phone that joins again serves the sign-ins it had, plus those of the phone it replaces.

The ticket is sealed with the relay's set key and names the phone, account, set and the membership to replace, not its handle, so a renamed phone is still the same one. The set checks everything twice: before it asks the phone for the grant and in the step that saves it. In that step the new phone joins and the replaced one leaves together, from that set only. A failure at any point leaves the replaced phone in place. If the grant was already issued but not saved, the relay tells the new phone to end it. If the relay stops at that moment it can't, so the phone reads the list again and ends the grant itself when it isn't there. If the dashboard adds the same phone at the same time, the grant the phone gave last is kept. Starts and finishes have their own limit of 60 a minute for each account, so they can't use up what other sign-ins need. A phone's access, permissions and other agents are never copied.

A phone's own secret can take another phone of the same account out of a connection this way. We accept that: the secret never leaves the phone, the phone has to approve and be connected, it only works inside that account, and the removed phone can be added again.

## Routing

Direct web and tailnet connections keep the existing protocol. For every set the Worker answers `initialize`, `server/discover`, `ping` and `tools/list` locally. The [relay schemas](../protocol/relay-mcp-tools.json) add a required free-text `device` to both tools. Discovery lists current handles with zero cache lifetime and tells the agent to run `receptor skill`, then `receptor help`. The `exec` description says the same, because some apps don't show instructions. Derive unique readable handles from phone names. Reserve `all`. A missing or unknown handle returns a tool error listing the devices, even for cached clients. Never guess, broadcast, queue, retry on another phone or choose a default. The instructions, the `exec` description and the phone's own guide all tell the agent the same: when a device doesn't answer, ask the owner to open Receptor on it, then try that one again, and never use another instead unless the owner says so. The agent can make parallel calls.

Validate the target before handling even a listing. For `exec` with exactly `receptor devices` or `receptor devices --json` the Worker answers without waking any phone. Never interpret shell syntax. The JSON form is

```json
{"devices":[{"device":"tablet","name":"Tablet","os":"android","status":"online"}]}
```

An optional `last_seen` gives the last contact. The [contract](../protocol/device-sets.json) lists all six statuses. An iPhone that isn't connected but that Receptor can try to wake with a push is `asleep`, not `offline`. An offline target returns an MCP tool error with exit 69, reason `device-offline`, the set's statuses and `advice`, the same rule with the device's handle in it. Nothing ran. A call over a usage limit returns exit 69, reason `over_limit` and `retry_after_s`. An iPhone that a push can wake but that never got the call returns `wake_timeout` with the same advice, and no list of other devices. If the call was sent and no answer came back, it may have run: the reply has exit 124, reason `outcome_unknown` and advice to check Activity before repeating it. The relay never sends a call twice after the phone may have had it. A member failure must never sign the agent out of the set.

For other calls strip only the selector and send the ordinary tool request with that phone's bearer. Stream the reply through its existing `PhoneDO`. No reply bytes pass through `AgentSetDO`.

## Reads and sends

The phone announces `x-receptor-device-sets: 1` on its socket only after the broker confirms support. The Worker sets that same header on member calls and adds `x-receptor-read-on` when another device may have supplied untrusted words. These are gateway-only headers. Handles use up to 64 lower-case ASCII letters and digits, with single hyphens between groups.

The gateway takes the connection grant from the authenticated principal. The broker resolves the grant, marks the source and returns a count of local reads. Check it again after execution. A changed count, a changed broker process or a running job at either check means `readUntrusted` is true on the final frame. An owner answering a question cannot erase that evidence. Receiving a warning alone does not count as another local read.

Register a running call before dispatch. Treat it as tainted until the phone's gateway `end` reports a clean completion. Missing reports, failed or cut streams and concurrent calls count as reads. Keep independent evidence for overlapping calls so a clean completion cannot erase another read.

On the next call to each other device, carry the source handle in the trusted gateway header. Discard caller-supplied signals. Mark the destination session before running the command so the normal SendGate rule applies. The reason tells the owner “<agent> recently read other people's words on <device>”. A missing delivery acknowledgement must leave the warning pending. A fetched file also taints its recipient.

## Files

`receptor files share <path> --device <d>` uses the source's send policy and names the target in Activity. Bind redemption to the target's authenticated identity. Knowing the link alone cannot open it.

`receptor files fetch <link> [--to DIR]` accepts only a Receptor download link on the target's own relay. Reject redirects outside that boundary. Stream into the agent's folder, defaulting to `~/inbox`. Remove partial files on failure. Record the read as `files.fetch` with the source device. Both phones must be reachable together. The relay stores no file bytes.

The Worker puts a sealed five-minute transfer credential on authenticated gateway calls. Only the receiving broker uses it. The source posts its private routed URL and target handle to the transfer path. The Worker seals the path and both membership IDs for that set. The broker returns only the resulting link. A target must send its own credential to open the link. The Worker checks both memberships and owner links before streaming from the source. Renaming keeps links valid. Removing and adding a device creates a new membership. The source enforces expiry and single use.

## Named approval

A phone advertising the approval header in [the contract](../protocol/device-sets.json) receives a named, expiring request on its existing gateway authorisation path. The relay generates the request from the selected owner phone and OAuth state. No agent header is forwarded for this. The phone acknowledges delivery within ten seconds. The relay binds subsequent checks to the returned pending ID. A receipt grants nothing. The phone still needs a number match and biometric approval.

The relay asks for JSON and draws every page itself. A phone that answers in JSON gives a status: `waiting` with the pending ID and the number to match, `answered` with the redirect, or `refused` with a reason. A phone that answers with its own page is read by `services/relay/src/approval/phone-page-answer.ts`, which takes only the pending ID and the number from it. Nothing else of a phone's page reaches the browser.

`approval-flow.ts` decides the step from the sealed sign-in: choose, ask, wait or finish. Opening or reloading a page changes nothing. Continue, Try again, Finish and Cancel are forms, and the page's script checks a waiting phone with `POST /api/approval/check`. Each step has its own address. An earlier step's address leads to the current one, so a second tab or Back can't repeat a step. Before the relay redeems a phone's code it marks the step, so two tabs can't redeem it twice. It redeems each code when the phone approves, not when the agent exchanges its own code, because the approval can end the phone's earlier tokens. The set also saves the question it asked a phone, and `unattended-approval.ts` finishes it from an alarm if the page is closed.

The last page sends the browser to the return address the AI app registered, with a link. On Android, an installed app can claim that address and take the return, even when the sign-in started on a web page in the browser and only that page can finish it. So when a tap on a web page in an Android browser opened the sign-in, the last page sends the same address and values as a form. Chrome keeps a form in the browser. `sign-in-start.ts` tells the two apart from the request headers the browser sets. A sign-in the app opened itself, a computer, an address on the same device and an app with its own kind of address keep the link.

Advance automatically to capable phones. For older phones name the phone that needs Connect an agent. On failure show progress and retry only that phone. A phone that goes offline while it waits keeps its request, and the page asks the owner to open Receptor on it. Finish keeps earlier approvals. Cancelling a dashboard addition invalidates its sealed step, including any outstanding receipt.

## Several sign-ins

The same AI app can be signed in on more than one computer or account, and it may use one client ID for all of them. The relay can't tell them apart by account, so it doesn't guess. Every sign-in joins the app's one entry on the dashboard.

- Each sign-in has its own key, renewal and list of phones. It reaches the phones approved in that sign-in, and phones the owner later adds to the entry with **Add a phone**. The relay checks the list on every call.
- Signing in never removes a phone from the entry and never ends another sign-in.
- All sign-ins share the phone's one connection for the app, with its mode, settings, pause and file links. Calls are counted for the entry.
- An approval on a phone replaces that phone's earlier tokens at the code exchange. The relay redeems each phone's code as soon as the owner approves and seals the new tokens to every sign-in allowed there. While that happens, a call gets "try again" and nobody is signed out.
- The owner can sign out one sign-in when there are two or more. A phone that no other sign-in uses leaves the entry, and its file links end.
- A sign-in that isn't used for 30 days ends by itself. An entry holds at most 10, and the next one ends the least recently used.
