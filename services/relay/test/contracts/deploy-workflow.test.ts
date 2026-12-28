import { readFileSync } from "node:fs";
import { test } from "node:test";
import assert from "node:assert/strict";

const workflow = readFileSync(new URL("../../../../.github/workflows/relay-deploy.yml", import.meta.url), "utf8");
const jobs = new Map(workflow.slice(workflow.indexOf("\njobs:")).split(/^  (?=\w+:$)/m).slice(1).map((job) => [job.slice(0, job.indexOf(":")), job]));
const jobOf = (name: string) => jobs.get(name) ?? assert.fail(`no ${name} job`);

test("the deploy builds the bundle and the dashboard files once, in the job that hashes them", () => {
  assert.deepEqual([...jobs.keys()], ["build", "deploy", "attest", "publish"]);
  for (const [name, job] of jobs) assert.equal(/--outdir|npm run build/.test(job), name === "build", name);
  assert.match(jobOf("build"), /find worker\/index\.js client -type f .*sha256sum > SHA256SUMS/);
});

test("what is uploaded to Cloudflare is exactly the hashed bundle and the hashed dashboard files", () => {
  const deploy = jobOf("deploy");
  assert.match(deploy, /wrangler deploy dist\/worker\/index\.js -c wrangler\.production\.toml --no-bundle --assets dist\/client /);
  assert.match(deploy, /diff <\(awk '\{ print \$2 \}' SHA256SUMS\) <\(find worker\/index\.js client -type f/);
  assert.equal(deploy.split("wrangler deploy").length, 2);
});

test("every job that uses the built files checks them against their hashes first", () => {
  for (const name of ["deploy", "attest", "publish"]) {
    const [download, check, use] = ["actions/download-artifact", "sha256sum -c SHA256SUMS", /wrangler deploy|attest-build|gh release/].map((part) => jobOf(name).search(part));
    assert.ok(download > 0 && download < check && check < use, name);
  }
});

test("a relay release is never GitHub's latest release, which the install page downloads the app from", () => {
  const command = jobOf("publish").match(/gh release create (?:.*\\\n)*.*/)?.[0] ?? assert.fail("no release command");
  assert.match(command, / --prerelease(?=\s|$)/);
  assert.match(command, / --latest=false(?=\s|$)/);
});
