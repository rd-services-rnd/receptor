import { PagePath } from "../../../src/api/owner-api.ts";
import { PageLink } from "../app/navigation.tsx";

export const LINK_CODE_ACTION = "Link again or switch accounts";

export function LinkSteps({ isOnPhonesPage = false }: { isOnPhonesPage?: boolean }) {
  return (
    <ol class="steps">
      <li>Open Receptor on the phone and tap Connect an agent.</li>
      <li>Sign in with the same account you use here. Confirm the link on your phone.</li>
      <li>{isOnPhonesPage ? "Your phone will appear here." : <>Return to <PageLink to={PagePath.Phones}>All phones</PageLink>.</>} You don't need a code.</li>
    </ol>
  );
}
