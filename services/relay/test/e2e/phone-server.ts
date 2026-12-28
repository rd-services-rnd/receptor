import { type ChildProcess, spawn } from "node:child_process";
import { createPublicKey } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { createInterface } from "node:readline";
import { GATEWAY, ZONE } from "../browser/support/hosts.ts";
import type { PhoneIdentity, RelayWorld } from "../browser/support/relay-world.ts";

const CLASSPATH_FILE = new URL("../../../../apps/android/server/build/relay-phone-classpath.txt", import.meta.url).pathname;
const EVENT_WAIT_MS = 30_000;

export type PhoneCommand = "approve" | "decline" | "hold" | "connections" | "offline" | "online" | "quit";
export type PhoneEvent = { event: string; linked?: boolean; client?: string; matchNumber?: string; kind?: string; ref?: string; refs?: string[] };

export interface PhoneServerSetup extends PhoneIdentity {
  name: string;
  clientId: string;
  redirect: string;
}

export class PhoneServer {
  private readonly events: PhoneEvent[] = [];
  private readonly errors: string[] = [];
  private wake = () => {};

  private constructor(private readonly process: ChildProcess) {
    createInterface({ input: process.stdout! }).on("line", (line) => {
      this.events.push(JSON.parse(line) as PhoneEvent);
      this.wake();
    });
    createInterface({ input: process.stderr! }).on("line", (line) => this.errors.push(line));
  }

  static start(world: RelayWorld, { id, secret, name, clientId, redirect }: PhoneServerSetup): PhoneServer {
    if (!existsSync(CLASSPATH_FILE)) throw new Error("Run ./gradlew :server:writeRelayPhoneClasspath in apps/android first");
    const java = process.env.JAVA_HOME === undefined ? "java" : `${process.env.JAVA_HOME}/bin/java`;
    const child = spawn(java, ["-Xmx256m", "-cp", readFileSync(CLASSPATH_FILE, "utf8"), "receptor.server.hosted.RelayPhoneProcessKt"], {
      stdio: ["pipe", "pipe", "pipe"],
      env: {
        PATH: process.env.PATH,
        RELAY_PHONE_CONTROL: `https://api.${ZONE}:${world.port}`, RELAY_PHONE_GATEWAY: GATEWAY, RELAY_PHONE_NAME: name,
        RELAY_PHONE_NARROW_KEY: toPublicKeyText(world.bindings.RELAY_NARROW_KEY),
        RELAY_PHONE_ENROLMENT_ID: id, RELAY_PHONE_ENROLMENT_SECRET: secret,
        RELAY_PHONE_CLIENT_DOCUMENTS: JSON.stringify([{ client_id: clientId, client_name: "Claude", redirect_uris: [redirect], token_endpoint_auth_method: "none" }]),
      },
    });
    return new PhoneServer(child);
  }

  send(command: PhoneCommand): void {
    this.process.stdin!.write(`${JSON.stringify({ do: command })}\n`);
  }

  async next(name: string): Promise<PhoneEvent> {
    const endsAtMs = Date.now() + EVENT_WAIT_MS;
    while (Date.now() < endsAtMs) {
      const found = this.events.findIndex(({ event }) => event === name);
      if (found >= 0) return this.events.splice(0, found + 1)[found];
      await Promise.race([new Promise<void>((resolve) => { this.wake = resolve; }), new Promise((resolve) => setTimeout(resolve, 500))]);
    }
    throw new Error(`The phone never said "${name}". It said ${JSON.stringify(this.events)} and logged:\n${this.errors.slice(-20).join("\n")}`);
  }

  async listRefs(): Promise<string[]> {
    this.send("connections");
    return (await this.next("connections")).refs!;
  }

  async stop(): Promise<void> {
    if (this.process.exitCode !== null) return;
    const exited = new Promise((resolve) => this.process.once("exit", resolve));
    this.send("quit");
    await exited;
  }
}

function toPublicKeyText(privateKeyText: string): string {
  const key = createPublicKey({ key: `-----BEGIN PRIVATE KEY-----\n${privateKeyText}\n-----END PRIVATE KEY-----`, format: "pem" });
  return key.export({ type: "spki", format: "der" }).toString("base64");
}
