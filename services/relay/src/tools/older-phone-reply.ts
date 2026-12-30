import { findCommandReply, followReply } from "./follow-reply.ts";

const USAGE_EXIT = 2;

export function replaceUnknownCommand(reply: Response, command: string, buildAnswer: () => Response): Promise<Response> {
  return followReply(reply, (message) => isUnknownCommand(message, command) ? async () => buildAnswer() : null);
}

export function isUnknownCommand(message: string, command: string): boolean {
  const reply = findCommandReply(message);
  const output = reply?.exit_code === USAGE_EXIT ? reply.output : null;
  if (typeof output !== "string") return false;
  const parent = command.slice(0, command.lastIndexOf(" "));
  const refusals = [`receptor: unknown command '${command}'`, `receptor: unknown command '${parent}'`, `receptor ${parent}: unknown option`];
  return refusals.some((refusal) => output.startsWith(refusal));
}
