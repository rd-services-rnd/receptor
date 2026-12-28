import type { ComponentChildren } from "preact";
import { useState } from "preact/hooks";
import { signOut } from "../api/owner-client.ts";
import { Button, type ButtonLook } from "../controls/button.tsx";
import { Tone } from "../controls/tone.ts";
import { useOwner } from "./owner-context.ts";

export function SignOutButton({ look, children }: { look?: ButtonLook; children: ComponentChildren }) {
  const { say } = useOwner();
  const [isBusy, setIsBusy] = useState(false);
  const leave = async () => {
    setIsBusy(true);
    if (await signOut()) return;
    setIsBusy(false);
    say({ tone: Tone.Problem, title: "Couldn't sign out.", lines: ["Check your internet connection, then try again."] });
  };
  return <Button look={look} isBusy={isBusy} onPress={() => void leave()}>{children}</Button>;
}
