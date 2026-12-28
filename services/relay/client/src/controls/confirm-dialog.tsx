import { useState } from "preact/hooks";
import type { Question } from "../app/owner-context.ts";
import { Button, ButtonLook } from "./button.tsx";
import { Dialog } from "./dialog.tsx";

export function ConfirmDialog({ question, onClose }: { question: Question; onClose: () => void }) {
  const [isBusy, setIsBusy] = useState(false);
  const { title, body, confirmLabel, busyLabel, isDestructive, onConfirm } = question;
  const confirm = async () => {
    setIsBusy(true);
    await onConfirm();
    onClose();
  };
  const actions = (
    <>
      <Button isFirstFocus isDisabled={isBusy} onPress={onClose}>Cancel</Button>
      <Button look={isDestructive ? ButtonLook.DangerInk : ButtonLook.Ink} isBusy={isBusy} onPress={() => void confirm()}>{isBusy ? busyLabel : confirmLabel}</Button>
    </>
  );
  return <Dialog title={title} isBusy={isBusy} onClose={onClose} actions={actions}>{body}</Dialog>;
}
