import type { PhoneReader } from "../api/phone-read.ts";
import type { Question } from "../app/owner-context.ts";

export function withReadAfter(question: Question, { read }: Pick<PhoneReader<object>, "read">): Question {
  return {
    ...question,
    onConfirm: async () => {
      const notice = await question.onConfirm();
      void read();
      return notice;
    },
  };
}
