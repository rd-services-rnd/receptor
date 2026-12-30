import { findCommandReply, followReply, parseObject } from "./follow-reply.ts";

export function followWithPicture(reply: Response, openPicture: (path: string) => Promise<Response>): Promise<Response> {
  return followReply(reply, (message) => {
    const path = findPicturePath(message);
    return path === null ? null : () => openPicture(path);
  });
}

export function findPicturePath(message: string): string | null {
  const reply = findCommandReply(message);
  if (reply === null || reply.isError || typeof reply.output !== "string") return null;
  for (const line of reply.output.split("\n")) {
    const path = parseObject(line)?.path;
    if (typeof path === "string") return path;
  }
  return null;
}
