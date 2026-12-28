import { useState } from "preact/hooks";
import { useOwner } from "../app/owner-context.ts";
import { Page } from "../app/page.tsx";
import { SignOutButton } from "../app/sign-out-button.tsx";
import { CopyField } from "../controls/copy-field.tsx";
import { FilterButtons } from "../controls/filters.tsx";
import { toVisible } from "../controls/visible-text.ts";
import { applyTheme, getStoredTheme, saveTheme, Theme, THEME_LABELS } from "../theme/theme-choice.ts";

const DELETE_ACCOUNT_PATH = "/delete-account";

function Appearance() {
  const [theme, setTheme] = useState(getStoredTheme());
  const choose = (chosen: Theme) => {
    applyTheme(chosen);
    saveTheme(chosen);
    setTheme(chosen);
  };
  return <FilterButtons label="Appearance" choices={Object.values(Theme).map((key) => ({ key, label: THEME_LABELS[key] }))} chosen={theme} onChoose={choose} />;
}

export function SettingsPage() {
  const { overview } = useOwner();
  return (
    <Page title="Settings">
      <div class="content narrow-content">
        <div class="panel settings">
          {(overview.accountLabel !== null || overview.canDeleteAccount) && <section class="setting"><h2>Linked account</h2><p>{overview.accountLabel === null ? "Email not known" : toVisible(overview.accountLabel)}</p></section>}
          {overview.hasAgents && <section class="setting"><h2>Receptor address</h2><div><CopyField text={toVisible(overview.receptorAddress)} label="Receptor address" /><p class="note">Agents use this address to reach your phones.</p></div></section>}
          <section class="setting"><h2>Appearance</h2><div><Appearance /><p class="note">Kept in this browser.</p></div></section>
          <section class="setting"><h2>Sign out</h2><div><SignOutButton>Sign out of this browser</SignOutButton><p class="note">Your agents stay connected.</p></div></section>
          {overview.canDeleteAccount && <section class="setting"><h2>Delete account</h2><div><a class="btn danger" href={DELETE_ACCOUNT_PATH}>Delete account…</a><p class="note">Ends access through your Receptor address. To stop direct connections too, open Connections on each Android phone and choose Disconnect everything.</p></div></section>}
        </div>
      </div>
    </Page>
  );
}
