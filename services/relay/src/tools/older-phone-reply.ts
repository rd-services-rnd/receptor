import { findCommandReply, followReply } from "./follow-reply.ts";

const USAGE_EXIT = 2;

export function replaceUnknownCommand(reply: Response, command: string, buildAnswer: () => Response): Promise<Response> {
  return followReply(reply, (message) => isUnknownCommand(message, command) ? async () => buildAnswer() : null);
}

export function isUnknownCommand(message: string, command: string): boolean {
  const reply = findCommandReply(message);
  if (reply === null || reply.exit_code !== USAGE_EXIT || typeof reply.output !== "string") return false;
  const parent = command.slice(0, command.lastIndexOf(" "));
  return reply.output.startsWith(`receptor: unknown command '${command}'`) || reply.output.startsWith(`receptor ${parent}: unknown option`);
}
