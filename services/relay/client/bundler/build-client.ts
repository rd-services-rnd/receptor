import { mkdir, rm, writeFile } from "node:fs/promises";
import { basename, dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { build, type Plugin } from "esbuild";
import { CLIENT_FILES_NAME } from "../../src/shared/client-files.ts";
import { buildShellHtml, SHELL_FILE } from "./shell-html.ts";
import { TOKEN_STYLES } from "./token-styles.ts";

const RELAY_FOLDER = fileURLToPath(new URL("../../", import.meta.url));
export const CLIENT_FOLDER = join(RELAY_FOLDER, "dist-client");

const HASH_IN_NAME = /-[A-Z0-9]{8}(?=\.\w+$)/;
const TOKENS_IMPORT = "theme-tokens.css";

const ASSET_HEADERS = `
  Cache-Control: public, max-age=31536000, immutable
  X-Content-Type-Options: nosniff
`;

function buildFileList(names: string[]): string {
  const entries = names.map((name) => [name.replace(HASH_IN_NAME, ""), `/assets/${name}`]);
  return `${JSON.stringify(Object.fromEntries(entries), null, 2)}\n`;
}

function buildHeadersFile(names: string[]): string {
  return names.map((name) => `/assets/${name}${ASSET_HEADERS}`).join("");
}

const themeTokens: Plugin = {
  name: "theme-tokens",
  setup(bundler) {
    bundler.onResolve({ filter: new RegExp(`^${TOKENS_IMPORT}$`) }, () => ({ path: TOKENS_IMPORT, namespace: "theme-tokens" }));
    bundler.onLoad({ filter: /.*/, namespace: "theme-tokens" }, () => ({ contents: TOKEN_STYLES, loader: "css" }));
  },
};

export async function buildClient(folder: string = CLIENT_FOLDER): Promise<void> {
  const { outputFiles } = await build({
    absWorkingDir: RELAY_FOLDER,
    entryPoints: { dashboard: "client/src/main.tsx", theme: "client/src/theme/theme-boot.ts", icon: "client/src/icon.svg", approval: "client/src/approval/approval-page.ts" },
    outdir: folder, entryNames: "assets/[name]-[hash]", assetNames: "assets/[name]-[hash]",
    bundle: true, minify: true, format: "iife", target: ["es2022", "chrome110", "firefox115", "safari16.4"],
    jsx: "automatic", jsxImportSource: "preact", loader: { ".svg": "copy" },
    plugins: [themeTokens], legalComments: "none", write: false, logLevel: "error",
  });
  const names = outputFiles.map(({ path }) => basename(path)).sort();
  const files = [
    ...outputFiles.map(({ path, contents }) => ({ path, contents })),
    { path: join(folder, SHELL_FILE), contents: buildShellHtml(names) },
    { path: join(folder, CLIENT_FILES_NAME), contents: buildFileList(names) },
    { path: join(folder, "_headers"), contents: buildHeadersFile(names) },
  ];
  await rm(folder, { recursive: true, force: true });
  for (const { path, contents } of files) {
    await mkdir(dirname(path), { recursive: true });
    await writeFile(path, contents);
  }
}
