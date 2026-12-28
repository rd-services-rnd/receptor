import { DARK_TOKENS, FACE, LIGHT_TOKENS, MONO } from "../../src/shared/theme-tokens.ts";

export const TOKEN_STYLES = `:root{${LIGHT_TOKENS};--face:${FACE};--mono:${MONO}}
@media(prefers-color-scheme:dark){:root:not(.light){${DARK_TOKENS}}}
:root.dark{${DARK_TOKENS}}`;
