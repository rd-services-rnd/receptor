import type { ComponentChildren } from "preact";
import { useId, useState } from "preact/hooks";
import { Button, ButtonLook } from "./button.tsx";
import { Dialog } from "./dialog.tsx";

interface FormDialogProps {
  title: string;
  extraAction?: ComponentChildren;
  onSave: () => Promise<boolean>;
  onClose: () => void;
  children: ComponentChildren;
}

export function FormDialog({ title, extraAction, onSave, onClose, children }: FormDialogProps) {
  const formId = useId();
  const [isBusy, setIsBusy] = useState(false);
  const save = async (event: Event) => {
    event.preventDefault();
    if (isBusy) return;
    setIsBusy(true);
    if (await onSave()) return onClose();
    setIsBusy(false);
  };
  const actions = (
    <>
      {extraAction}
      <Button isDisabled={isBusy} onPress={onClose}>Cancel</Button>
      <Button look={ButtonLook.Ink} type="submit" form={formId} isBusy={isBusy}>{isBusy ? "Saving…" : "Save"}</Button>
    </>
  );
  return <Dialog title={title} isBusy={isBusy} onClose={onClose} actions={actions}><form id={formId} onSubmit={(event) => void save(event)}>{children}</form></Dialog>;
}
