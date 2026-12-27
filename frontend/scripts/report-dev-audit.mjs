import { spawnSync } from "node:child_process";
import { appendFileSync } from "node:fs";

const onWindows = process.platform === "win32";
const result = spawnSync(
  onWindows ? (process.env.ComSpec ?? "cmd.exe") : "npm",
  onWindows ? ["/d", "/s", "/c", "npm audit --json"] : ["audit", "--json"],
  { encoding: "utf8" },
);

if (result.error || !result.stdout) {
  console.error("Development audit could not run:", result.error ?? result.stderr);
  process.exit(1);
}

let report;
try {
  report = JSON.parse(result.stdout);
} catch {
  console.error("Development audit did not return valid JSON.");
  process.exit(1);
}

if (!report.vulnerabilities || typeof report.metadata?.vulnerabilities?.total !== "number") {
  console.error("Development audit response is incomplete.");
  process.exit(1);
}

const findings = Object.entries(report.vulnerabilities);
const advisoryIds = new Set(findings.flatMap(([, item]) => item.via)
  .filter((via) => typeof via === "object" && via !== null)
  .map((via) => via.url?.split("/").at(-1)));
const count = report.metadata.vulnerabilities;
const message = findings.length === 0
  ? "Development audit: no vulnerabilities reported."
  : `Development audit: ${findings.length} affected packages; direct advisory IDs: ${[...advisoryIds].join(", ") || "none"}.`;

console.log(message);
if (process.env.GITHUB_STEP_SUMMARY) {
  appendFileSync(process.env.GITHUB_STEP_SUMMARY, `### Development dependency audit\n\n${message}\n\n`);
}

if (result.status !== 0 || findings.length > 0 || count.total > 0) {
  console.error("Development audit found vulnerabilities or did not complete successfully.");
  if (findings.length) console.error("Affected packages:", findings.map(([name]) => name).join(", "));
  if (advisoryIds.size) console.error("Advisory IDs:", [...advisoryIds].join(", "));
  process.exit(1);
}
