import type { ComponentChildren } from "preact";
import { PagePath } from "../../../src/api/owner-api.ts";
import { Empty } from "../controls/panel.tsx";
import { PageLink } from "./navigation.tsx";
import { Page } from "./page.tsx";

export function MissingPage({ title = "Page not found", children }: { title?: string; children?: ComponentChildren }) {
  return (
    <Page title={title}>
      <div class="content">
        <div class="panel">
          <Empty>
            {children ?? <p>There's no page at this address. Check it for a typing mistake.</p>}
            <p><PageLink to={PagePath.Phones} class="btn">All phones</PageLink></p>
          </Empty>
        </div>
      </div>
    </Page>
  );
}
