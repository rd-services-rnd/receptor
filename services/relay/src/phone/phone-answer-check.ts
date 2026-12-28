import { REQUEST_ID_BYTES } from "../gateway/gateway-binary.ts";
import { buildRequestFrames, type GatewayFrame } from "../gateway/gateway-frame.ts";
import { HEALTH_PATH } from "../gateway/gateway-path.ts";
import { JSON_TYPE } from "../shared/json-reply.ts";
import { randomHex } from "../shared/logic.ts";

export const PHONE_ANSWER_TIMEOUT_MS = 20_000;

interface RunningCheck {
  answer: Promise<boolean>;
  finish: (isAnswering: boolean) => void;
}

export class PhoneAnswerCheck {
  private running: RunningCheck | null = null;

  constructor(private readonly sendToPhone: (frame: GatewayFrame) => boolean) {}

  askPhone(): Promise<boolean> {
    if (this.running !== null) return this.running.answer;
    const sent = buildRequestFrames(randomHex(REQUEST_ID_BYTES), "GET", HEALTH_PATH, { accept: JSON_TYPE }, "").every((frame) => this.sendToPhone(frame));
    if (!sent) return Promise.resolve(false);
    let resolveAnswer!: (isAnswering: boolean) => void;
    const answer = new Promise<boolean>((resolve) => { resolveAnswer = resolve; });
    const deadline = setTimeout(() => this.running?.finish(false), PHONE_ANSWER_TIMEOUT_MS);
    this.running = {
      answer,
      finish: (isAnswering) => {
        clearTimeout(deadline);
        this.running = null;
        resolveAnswer(isAnswering);
      },
    };
    return answer;
  }

  finishAsAnswered(): void {
    this.running?.finish(true);
  }
}
