# Contributing

Thanks for taking a look. Bug reports, fixes and questions are all welcome.

## Reporting a bug

Search the [open issues](https://github.com/rd-services-rnd/receptor/issues) first. If someone has reported the same thing, any extra detail you can add there helps. Otherwise open a new issue with your Receptor version, your phone and the shortest steps that show the problem.

Issues are public, so remove names, messages, tokens and anything else private from logs and screenshots. For security problems, follow [SECURITY.md](SECURITY.md) instead.

## Making a change

Small, clear fixes can go straight to a pull request. For a new feature, a new dependency or a change to how something works, open a [proposal](https://github.com/rd-services-rnd/receptor/issues/new/choose) first. We keep Receptor small and turn some ideas down, so please check with us before you spend a week on one.

1. Set up the part you want to change with [Building Receptor](docs/building.md). You don't need everything installed.
2. Read [How Receptor is built](docs/architecture.md), then `AGENTS.md` in the main folder and in the folder you're changing. The rules in them are the same for people and coding agents. If you don't use an agent, skip the steps that name a skill, and a maintainer will cover them in review.
3. For a bug, write a test that fails because of it, then fix it.
4. Run the tests for the parts you touched, and the convention tests, which check the whole repository.
5. Open a draft pull request that does one thing. Say what was wrong, what you changed and how you checked it. If the change is visible, add before and after screenshots with made-up data.

Checks run on every pull request. A maintainer reviews it and merges it as a single commit. GitHub's stacks need every branch in this repository, so from a fork, send one pull request at a time.

## Two rules that surprise people

**Almost no code comments.** The build fails if there are more than a handful. We put the explanation in names, types and tests, where it can't go out of date without something breaking. If a phone does something odd that no name or test can explain, one line is fine.

**Two tools, for good.** Receptor offers AI apps two tools, `exec` and `view`. New abilities become `receptor` commands, never a third tool on the phone. Some AI apps want one tool for each action, so our server also lists every command as its own tool at `/tools/mcp` and turns each call into `exec` or `view`. If you add a command, add its entry to `services/relay/src/tools/named-tools.json` too. A test fails if one is missing.

## Working with coding agents

Receptor fully welcomes agentic software engineering, and we work that way ourselves. Use whichever agent you like. `AGENTS.md` gives it the rules, and the skills in `.agents/skills` cover reviews and finishing a branch.

You're still responsible for the change. Please read it, understand it and test it before you ask someone else to review it.

## Licence

By contributing, you agree that your work is released under the [MIT licence](LICENSE), like the rest of Receptor. The licence doesn't cover the Receptor name and logo. [TRADEMARK.md](TRADEMARK.md) explains what that means for a fork.
