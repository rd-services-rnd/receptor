import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import test from "node:test";

const workflow = readFileSync(new URL("../.github/workflows/retry-runner.yml", import.meta.url), "utf8");
const AsyncFunction = (async () => {}).constructor;
const run = new AsyncFunction("github", "context", workflow.split("script: |\n")[1]);
const unassigned = { conclusion: "cancelled", runner_id: 0, runner_name: "", steps: [] };
const failed = { conclusion: "failure", runner_id: 1, runner_name: "hosted", steps: [{ conclusion: "failure" }] };

async function retries(jobs, attempt = 1, latest = attempt) {
  const calls = [];
  const github = {
    paginate: async () => jobs,
    request: async (route, params) => {
      if (route.startsWith("GET ")) return { data: { run_attempt: latest, conclusion: "failure" } };
      calls.push([route, params.run_id]);
    },
  };
  await run(github, { payload: { workflow_run: { id: 42, run_attempt: attempt } }, repo: {} });
  return calls;
}

test("only failed jobs are retried when the runner was never assigned", async () => {
  const jobs = [{ conclusion: "success" }, unassigned, { conclusion: "skipped" }];
  assert.deepEqual(await retries(jobs, 2), [["POST /repos/{owner}/{repo}/actions/runs/{run_id}/rerun-failed-jobs", 42]]);
});

test("one real failure, a runner or a step prevents a retry", async () => {
  for (const job of [failed, { ...unassigned, runner_id: 1 }, { ...unassigned, steps: [{}] }]) {
    assert.deepEqual(await retries([unassigned, job]), []);
  }
});

test("empty, superseded and third attempts are left alone", async () => {
  assert.deepEqual(await retries([]), []);
  assert.deepEqual(await retries([unassigned], 1, 2), []);
  assert.deepEqual(await retries([unassigned], 3), []);
});

test("every workflow eligible for retry only checks the build", () => {
  const directory = new URL("../.github/workflows/", import.meta.url);
  const workflows = readdirSync(directory)
    .filter(file => /\.ya?ml$/.test(file))
    .map(file => readFileSync(new URL(file, directory), "utf8"));
  const names = workflow.match(/^    workflows: \[([^\]]+)\]$/m)[1].split(", ");
  for (const name of names) {
    const matches = workflows.filter(text => text.startsWith(`name: ${name}\n`));
    assert.equal(matches.length, 1, name);
    const jobs = matches[0].split("\njobs:\n")[1];
    const commands = jobs.replace(/npx wrangler deploy (?:-c wrangler\.production\.toml )?--dry-run /g, "");
    assert.doesNotMatch(commands, /deploy|release|publish|upload|:\s*write\b/i, name);
  }
});
