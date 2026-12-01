#!/usr/bin/env node
// Twin guard (docs/adr/0009-shared-feature-architecture.md): logic listed in Tools/ci/twins.json exists twice
// until iOS adopts the core types. A PR that changes one side of a pair must change the other, or say why with
// a line "twin-ok: <reason>" in its body (PR_BODY). In CI a miss fails; locally it only warns.
//   node Tools/ci/check-twins.mjs [base-ref]        (default: $TWIN_BASE or origin/main)
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';

const base = process.argv[2] || process.env.TWIN_BASE || 'origin/main';
const { twins } = JSON.parse(readFileSync(new URL('./twins.json', import.meta.url), 'utf8'));

let changed;
try {
  changed = new Set(execFileSync('git', ['diff', '--name-only', `${base}...HEAD`], { encoding: 'utf8' }).split('\n').filter(Boolean));
} catch {
  console.log(`check-twins: no merge base with ${base}; skipped`);
  process.exit(0);
}

const body = process.env.PR_BODY || '';
const excused = /^\s*twin-ok:\s*\S/im.test(body);
const misses = twins.filter((t) => changed.has(t.ios) !== changed.has(t.core));
if (misses.length === 0) {
  console.log('check-twins: ok');
  process.exit(0);
}
for (const t of misses) {
  const [done, missing] = changed.has(t.ios) ? [t.ios, t.core] : [t.core, t.ios];
  console.log(`check-twins: ${done} changed but its twin ${missing} did not (${t.what}).`);
}
if (excused) {
  console.log('check-twins: excused by "twin-ok:" in the PR body');
  process.exit(0);
}
if (process.env.CI) {
  console.log('Change both sides, or add a line "twin-ok: <reason>" to the PR body.');
  process.exit(1);
}
console.log('check-twins: warning only outside CI');
