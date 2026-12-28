export const ACCOUNT_TEST_VECTOR = {
  accepted: [
    ["owner@example.com", "owner@example.com"],
    ["  owner@example.com \n", "owner@example.com"],
    ["o'brien+receptor@example.com", "o'brien+receptor@example.com"],
    ["a@b", "a@b"],
    ["!@~", "!@~"],
    [`${"a".repeat(252)}@b`, `${"a".repeat(252)}@b`],
  ],
  refused: [
    "", "   ", "@", "ab", "a@", "@a", "@@@", "owner.example.com", "@example.com", "owner@", "a@b@c", "a@@b", "@a@",
    `${"a".repeat(253)}@b`,
    "own er@example.com", "own\ter@example.com", "own\ner@example.com", "owner\u0000@example.com", "owner@exam\u007fple.com",
    "\u0430dmin@example.com", "admin@ex\u0430mple.com", "admin@\u0435xample.com",
    "\u05d0\u05d1@example.com", "owner@\u0627\u0628.com",
    "owner\u3164@example.com", "owner\u2800@example.com", "own\u00ader@example.com", "own\u061cer@example.com",
    "\u00fcn\u00ef@ex\u00e4mple.com",
    "own\u200ber@example.com", "own\u200eer@example.com", "own\u202eer@example.com", "owner@example.com\u202e", "own\u2066er@example.com",
    "own\ufeffer@example.com", "own\u2028er@example.com", "own\u2029er@example.com", "own\u0085er@example.com", "own\u00a0er@example.com",
    "owner\uff20example.com", "\uff4fwner@example.com",
    "a\ud83d\ude00@b.c", "\u540d\u524d@\u4f8b\u3048.jp",
  ],
} as const;
