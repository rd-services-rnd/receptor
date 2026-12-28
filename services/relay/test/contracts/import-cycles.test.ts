import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import ts from "typescript";

const root = fileURLToPath(new URL("../../src/", import.meta.url));

function runtimeImports(file: string): string[] {
  const source = ts.createSourceFile(file, readFileSync(join(root, file), "utf8"), ts.ScriptTarget.Latest);
  const imports: string[] = [];
  for (const statement of source.statements) {
    if (!ts.isImportDeclaration(statement) && !ts.isExportDeclaration(statement)) continue;
    const specifier = statement.moduleSpecifier;
    if (!specifier || !ts.isStringLiteral(specifier) || !specifier.text.startsWith(".")) continue;
    if (ts.isImportDeclaration(statement) ? statement.importClause?.isTypeOnly : statement.isTypeOnly) continue;
    const bindings = ts.isImportDeclaration(statement) ? statement.importClause?.namedBindings : statement.exportClause;
    if (bindings && (ts.isNamedImports(bindings) || ts.isNamedExports(bindings)) &&
        bindings.elements.length && bindings.elements.every(element => element.isTypeOnly) &&
        !(ts.isImportDeclaration(statement) && statement.importClause?.name)) continue;
    imports.push(join(dirname(file), specifier.text).replace(/\.js$/, ".ts"));
  }
  return imports;
}

test("runtime imports have no cycles", () => {
  const files = readdirSync(root, { recursive: true }).filter(file => file.endsWith(".ts"));
  const graph = new Map(files.map(file => [file, runtimeImports(file)]));
  const cycles = new Set<string>();
  function visit(first: string, path: string[]) {
    for (const next of graph.get(path.at(-1)!) ?? []) {
      if (next === first) cycles.add([...path, first].join(" -> "));
      else if (next > first && !path.includes(next)) visit(first, [...path, next]);
    }
  }
  for (const file of files) visit(file, [file]);
  assert.deepEqual([...cycles], []);
});
