---
name: receptor-errors
description: Handle refusals and timeouts.
---

Check the exit code. For usage errors (2), check the command's help. For a refusal (77), read the reason and stop.

After a timeout (124) or an interrupted action, check the result before trying again. Never repeat a send or deletion on a guess.

If this phone doesn't answer, ask the owner to open Receptor on it or tap its notification, then try it again. Never use another device instead unless the owner says so.
