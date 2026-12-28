export const PACKAGE_NAME_PATTERN = "[a-z][a-z0-9_]*(\\.[a-z0-9_]+){2,}";

export const NAME_AND_REF_DETAIL_ACTIONS: readonly string[] = ["revoke", "remote.revoke"];

export const MISSING_AGENT_OUTCOME = "no such connection";
export const MISSING_AGENT_REF_DETAIL_ACTIONS: readonly string[] = ["remote.pause_agent", "remote.revoke"];

export const PAUSE_PLACE_DETAIL_ACTIONS: readonly string[] = ["access.pause", "remote.pause"];
export const PAUSE_PLACES_THE_ACTION_NAMES: readonly string[] = ["Receptor", "your dashboard"];
export const PAUSE_PLACE_PHRASE = "From {place}";

export const DETAIL_PART_SEPARATOR = ": ";

export const CODE_RUN_ACTION = "runtime.exec";
export const PROGRAM_EXIT_OUTCOME_PATTERN = "^exit [1-9][0-9]*$";
export const AGENT_AND_SANDBOX_DETAIL_ACTIONS: readonly string[] = ["sandbox.delete"];
export const RISK_DETAIL_ACTIONS: readonly string[] = ["risk.on", "risk.off", "risk.used"];
export const RISK_KEPT_ON_ENDING = " (kept on)";

export const COMMAND_ACTION = "cmd";
export const COMMAND_REFUSAL_FIELD = "reason";

export const TEXT_SENT_ACTION = "sms.send";
export const TEXT_SENT_DETAIL_PATTERN = "^to (.+?) (\\+[0-9]+): ([\\s\\S]*)$";
