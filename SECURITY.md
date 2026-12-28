# Reporting a security problem

Please don't open a public issue. Use [Report a vulnerability](https://github.com/rd-services-rnd/receptor/security/advisories/new) instead. Only you and the maintainers can see it. If you don't have a GitHub account, email [privacy@receptor.sh](mailto:privacy@receptor.sh) with "Security" in the subject.

Tell us:

- which version you tested, and on which phone or service
- what an attacker needs first, such as a connected agent or an app on the same phone
- the steps to reproduce it
- what the attacker gains

Please test on your own phone and account with made-up data, and leave out real tokens, PINs, messages and personal details. Don't test against other people's accounts or try to overload our server.

Please give us time to release a fix before you publish the details.

## What counts

We especially want to hear about ways for an agent to do more than its mode allows, avoid an approval, hide something from Activity or undo a pause. The same goes for one account reaching another account's phone, and for another app on the phone posing as part of Receptor.

Some risks are known and explained in [Safety and privacy](docs/safety.md). For example, a script with internet access can send out data the agent already has. You don't need to report those, unless you've found that they go further than we say.

Only the latest release gets security fixes.
