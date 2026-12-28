import type { Phone } from "../../../src/api/owner-api.ts";
import { toPhoneName } from "../agents/agent-names.ts";
import type { PhoneReader } from "../api/phone-read.ts";
import { Button, ButtonLook } from "../controls/button.tsx";
import { IconName } from "../controls/icon.tsx";
import { Time, TimeForm } from "../controls/time.tsx";
import { type PhoneList, toReadProblemText } from "./read-problem.ts";

export function ReadLine({ phone, reader, list, relayText }: { phone: Phone; reader: PhoneReader<object>; list: PhoneList; relayText?: string }) {
  const name = toPhoneName(phone);
  const { value, problem, isReading, read } = reader;
  const known = value !== null
    ? <>Read from {name} <Time atMs={value.atMs} form={TimeForm.InSentence} />.</>
    : <>{relayText ?? "Showing what your Receptor account knows."}</>;
  const problemText = problem === null || isReading ? null : toReadProblemText(problem, phone, name, list);
  const canRead = phone.isConnected && problemText?.canTryAgain !== false;
  return (
    <span class="read-line" role="status">
      <span>{isReading && value === null ? `Reading from ${name}…` : <>{problemText !== null && <>{problemText.text} </>}{!phone.isConnected && problemText === null && <>{name} is disconnected. </>}{known}</>}</span>
      {canRead && <Button look={ButtonLook.Quiet} icon={IconName.Refresh} label={`Read again from ${name}`} isBusy={isReading} onPress={() => void read()} />}
    </span>
  );
}
