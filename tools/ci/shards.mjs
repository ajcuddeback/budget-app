#!/usr/bin/env node
// Splits a slow test suite across CI runners, and proves the pieces add back up to the whole.
//
//   node tools/ci/shards.mjs list <suite>                  every test unit, one per line
//   node tools/ci/shards.mjs pick <suite> <index> <total>  the units of shard <index> (1-based)
//   node tools/ci/shards.mjs check <suite> <shard-dir>...  the completeness guard (below);
//        backend-it also needs --compiled <file>, the list compiled-its wrote in Backend checks
//   node tools/ci/shards.mjs compiled-its <test-classes> <out>  the concrete *IT classes javac made
//   node tools/ci/shards.mjs timings <suite> <shard-dir>... a fresh timings file, from what ran
//   node tools/ci/shards.mjs merge-lcov <out> <lcov>...    one lcov file from several
//   node tools/ci/shards.mjs require-success               every job in $NEEDS succeeded
//   node tools/ci/shards.mjs --selfcheck                   prove each of the above refuses
//
// Suites: `backend-it` (a unit is an integration test class), `mobile` (a Flutter test file) and
// `ui` (a Playwright spec file of the live run; the check counts its tests one by one).
//
// Assignment is deterministic and needs no list kept by hand. Every unit found in the source tree
// is weighted by its time in tools/ci/timings/<suite>.tsv, or by the median there if it is new,
// and the units go heaviest first to the lightest shard (ties: by name, then the lower shard).
// Every shard computes the same answer from the same checkout, and a new test lands somewhere
// without anyone touching a file. The timings only balance the shards; they never decide whether
// a test runs.
//
// The guard is the point. A shard that ran nothing, a class two shards both ran, a class no shard
// ran, a failure, a shard with no coverage data: each fails the aggregate job, which is the job
// branch protection requires, so a sharding mistake cannot turn into a test that silently stopped
// running. It checks what the shards report they RAN, never what they were asked to run. For the
// backend it also checks the source-tree list against the compiled classes, a second way of
// finding the ITs that shares nothing with the first, and it refuses a class or test that ran with
// every test skipped unless tools/ci/all-skipped.txt names it.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const TIMINGS_DIR = path.join(ROOT, 'tools', 'ci', 'timings');

// ------------------------------------------------------------------------------------------ units

function walk(dir) {
  const out = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...walk(full));
    else out.push(full);
  }
  return out;
}

/**
 * Failsafe's `**\/*IT.java`, less abstract classes, which it skips and so never report. Read from
 * the source, so a guess: the Backend job checks it against the compiled classes (compiledIts).
 */
function backendItUnits(base = path.join(ROOT, 'backend', 'src', 'test', 'java')) {
  const modifier = '(?:public|protected|private|static|final|sealed|non-sealed|strictfp)\\s+';
  return walk(base)
    .filter((f) => f.endsWith('IT.java'))
    .filter((f) => {
      const name = path.basename(f, '.java');
      // A declaration at the start of a line, so a Javadoc's "abstract class FooIT" is not one.
      const declared = new RegExp(`^[ \\t]*(?:${modifier})*abstract\\s+(?:${modifier})*class\\s+${name}\\b`, 'm');
      return !declared.test(fs.readFileSync(f, 'utf8'));
    })
    .map((f) => path.relative(base, f).slice(0, -'.java'.length).split(path.sep).join('.'))
    .sort();
}

/** A class file's access_flags, the u2 after the constant pool (JVMS 4.1). */
function accessFlags(bytes) {
  if (bytes.length < 10 || bytes.readUInt32BE(0) !== 0xcafebabe) throw new Error('not a class file');
  const count = bytes.readUInt16BE(8);
  let at = 10;
  for (let i = 1; i < count; i++) {
    const tag = bytes[at];
    if (tag === 1) at += 3 + bytes.readUInt16BE(at + 1); // Utf8
    else if ([3, 4, 9, 10, 11, 12, 17, 18].includes(tag)) at += 5;
    else if (tag === 5 || tag === 6) { at += 9; i++; } // Long and Double take two slots
    else if ([7, 8, 16, 19, 20].includes(tag)) at += 3;
    else if (tag === 15) at += 4; // MethodHandle
    else throw new Error(`unknown constant pool tag ${tag}`);
  }
  return bytes.readUInt16BE(at);
}

const ACC_INTERFACE = 0x0200;
const ACC_ABSTRACT = 0x0400;

/** The top-level *IT classes javac compiled that failsafe can run: neither abstract nor an interface. */
function compiledIts(testClasses) {
  return walk(testClasses)
    .filter((f) => f.endsWith('IT.class') && !path.basename(f).includes('$'))
    .filter((f) => (accessFlags(fs.readFileSync(f)) & (ACC_ABSTRACT | ACC_INTERFACE)) === 0)
    .map((f) => path.relative(testClasses, f).slice(0, -'.class'.length).split(path.sep).join('.'))
    .sort();
}

/** Units that may run with every test skipped: committed, reviewed, and empty to begin with. */
function allowedAllSkipped() {
  const file = path.join(ROOT, 'tools', 'ci', 'all-skipped.txt');
  return new Set(
    fs.readFileSync(file, 'utf8').split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('#')),
  );
}

/** What `flutter test` runs with no arguments: every *_test.dart under mobile/test. */
function mobileUnits() {
  const base = path.join(ROOT, 'mobile');
  return walk(path.join(base, 'test'))
    .filter((f) => f.endsWith('_test.dart'))
    .map((f) => path.relative(base, f).split(path.sep).join('/'))
    .sort();
}

/**
 * The spec files of the live UI run, relative to tools/ui/specs as Playwright names them. Not
 * specs/docs/, which holds the user-guide captures (`@doc`), a different run. A spec the run's
 * filters leave empty only costs its shard nothing; the check compares against Playwright's own
 * unsharded list, so a test this misses fails the UI validation job.
 */
function uiUnits() {
  const base = path.join(ROOT, 'tools', 'ui', 'specs');
  const specs = walk(base)
    .filter((f) => f.endsWith('.spec.ts'))
    .map((f) => path.relative(base, f).split(path.sep).join('/'))
    .filter((f) => !f.startsWith('docs/'))
    .sort();
  // Playwright matches each file argument case-insensitively, so two specs differing only in case
  // would both run in one shard and break the exactly-once check. Refuse them here instead.
  const seen = new Map();
  for (const f of specs) {
    const key = f.toLowerCase();
    if (seen.has(key)) throw new Error(`spec files differ only in case: ${seen.get(key)} and ${f}`);
    seen.set(key, f);
  }
  return specs;
}

function units(suite) {
  if (suite === 'backend-it') return backendItUnits();
  if (suite === 'mobile') return mobileUnits();
  if (suite === 'ui') return uiUnits();
  throw new Error(`no unit list for suite "${suite}"`);
}

// ------------------------------------------------------------------------------------- assignment

function readTimings(suite) {
  const file = path.join(TIMINGS_DIR, `${suite}.tsv`);
  const timings = new Map();
  let text = '';
  try {
    text = fs.readFileSync(file, 'utf8');
  } catch {
    return timings; // no timings yet: every unit weighs the same
  }
  for (const line of text.split('\n')) {
    if (!line.trim() || line.startsWith('#')) continue;
    const [seconds, unit] = line.split('\t');
    const value = Number(seconds);
    if (!unit || !Number.isFinite(value) || value < 0) throw new Error(`${file}: bad line: ${line}`);
    timings.set(unit.trim(), value);
  }
  return timings;
}

function median(values) {
  if (values.length === 0) return 1;
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.floor(sorted.length / 2)];
}

/** Every unit in exactly one of `total` shards. Pure: same inputs, same answer. */
function assign(unitList, timings, total) {
  if (!Number.isInteger(total) || total < 1) throw new Error(`bad shard total: ${total}`);
  const fallback = median([...timings.values()]);
  const weighted = [...new Set(unitList)]
    .map((unit) => ({ unit, weight: timings.has(unit) ? timings.get(unit) : fallback }))
    .sort((a, b) => b.weight - a.weight || (a.unit < b.unit ? -1 : a.unit > b.unit ? 1 : 0));
  const shards = Array.from({ length: total }, () => ({ load: 0, units: [] }));
  for (const { unit, weight } of weighted) {
    let lightest = 0;
    for (let i = 1; i < total; i++) if (shards[i].load < shards[lightest].load) lightest = i;
    shards[lightest].load += weight;
    shards[lightest].units.push(unit);
  }
  return shards.map((s) => ({ load: s.load, units: s.units.sort() }));
}

function shardArgs(index, total) {
  const i = Number(index);
  const n = Number(total);
  if (!Number.isInteger(i) || !Number.isInteger(n) || n < 1 || i < 1 || i > n) {
    throw new Error(`shard must be <index> <total> with 1 <= index <= total, got "${index} ${total}"`);
  }
  return { i, n };
}

// ---------------------------------------------------------------------------------- shard evidence

/** The failsafe reports a backend shard produced: outer class -> { tests, failed, skipped }. */
function backendEvidence(dir) {
  const reports = path.join(dir, 'failsafe-reports');
  const ran = new Map();
  let files = [];
  try {
    files = fs.readdirSync(reports).filter((f) => /^TEST-.+\.xml$/.test(f));
  } catch {
    /* reported below as a shard with no reports */
  }
  for (const file of files) {
    const name = file.slice('TEST-'.length, -'.xml'.length);
    const outer = name.split('$')[0];
    const head = fs.readFileSync(path.join(reports, file), 'utf8').match(/<testsuite\b[^>]*>/);
    const attr = (key) => Number(head?.[0].match(new RegExp(`\\b${key}="(\\d+)"`))?.[1] ?? NaN);
    const entry = ran.get(outer) ?? { tests: 0, failed: 0, skipped: 0 };
    entry.tests += attr('tests');
    entry.failed += attr('failures') + attr('errors');
    entry.skipped += attr('skipped');
    if (!head || [entry.tests, entry.failed, entry.skipped].some(Number.isNaN)) entry.unreadable = file;
    ran.set(outer, entry);
  }
  return ran;
}

/** The test files a mobile shard ran, from `flutter test --file-reporter json:tests.json`. */
function mobileEvidence(dir) {
  const ran = new Map();
  let text = '';
  try {
    text = fs.readFileSync(path.join(dir, 'tests.json'), 'utf8');
  } catch {
    return { ran, done: null };
  }
  const suites = new Map();
  const testSuite = new Map();
  let done = null;
  for (const line of text.split('\n')) {
    if (!line.startsWith('{')) continue;
    const event = JSON.parse(line);
    if (event.type === 'suite') {
      const at = event.suite.path.indexOf('/mobile/test/');
      const unit = at >= 0 ? event.suite.path.slice(at + '/mobile/'.length) : event.suite.path;
      suites.set(event.suite.id, unit);
      ran.set(unit, ran.get(unit) ?? { tests: 0, failed: 0, skipped: 0 });
    } else if (event.type === 'testStart') {
      testSuite.set(event.test.id, event.test.suiteID);
    } else if (event.type === 'testDone' && !event.hidden) {
      const entry = ran.get(suites.get(testSuite.get(event.testID)));
      if (entry) {
        entry.tests += 1;
        // Flutter reports a `skip:` test as a success with skipped: true.
        if (event.skipped === true) entry.skipped += 1;
        else if (event.result !== 'success') entry.failed += 1;
      }
    } else if (event.type === 'done') {
      done = event.success === true;
    }
  }
  return { ran, done };
}

/** Every test in a Playwright JSON report (or `--list --reporter=json`), with its outcome. */
function playwrightTests(file) {
  const report = JSON.parse(fs.readFileSync(file, 'utf8'));
  const tests = [];
  const visit = (suite, titles) => {
    const here = suite.title && suite.title !== suite.file ? [...titles, suite.title] : titles;
    for (const spec of suite.specs ?? []) {
      for (const test of spec.tests ?? []) {
        const id = [test.projectName, `${spec.file}:${spec.line}:${spec.column}`, ...here, spec.title];
        tests.push({ id: id.join(' › '), status: test.status });
      }
    }
    for (const child of suite.suites ?? []) visit(child, here);
  };
  for (const suite of report.suites ?? []) visit(suite, []);
  return tests;
}

// ---------------------------------------------------------------------------------- the guard

/**
 * Problems, as lines (none: every expected unit ran exactly once and passed), and a summary.
 * `compiled` (backend-it): the ITs found in the compiled classes, which must match `expected`.
 * `allowSkipped`: units that may run with every test skipped.
 */
function checkShards(suite, expected, shardDirs, { compiled = null, allowSkipped = new Set() } = {}) {
  const problems = [];
  if (shardDirs.length === 0) return { problems: ['no shard folders given'], summary: '' };
  const ranIn = new Map(); // unit -> [shard names]
  let tests = 0;

  for (const dir of shardDirs) {
    const shard = path.basename(dir);
    if (!fs.existsSync(dir) || !fs.statSync(dir).isDirectory()) {
      problems.push(`${shard}: not a folder (did its artifact download?)`);
      continue;
    }
    let ran;
    if (suite === 'backend-it') {
      ran = backendEvidence(dir);
      const exec = fs.readdirSync(dir).filter((f) => f.endsWith('.exec'));
      if (exec.length === 0 || exec.every((f) => fs.statSync(path.join(dir, f)).size === 0)) {
        problems.push(`${shard}: no JaCoCo execution data, so its coverage would be lost from the merge`);
      }
    } else if (suite === 'mobile') {
      const evidence = mobileEvidence(dir);
      ran = evidence.ran;
      if (evidence.done !== true) problems.push(`${shard}: tests.json does not record a successful finish`);
      if (!fs.existsSync(path.join(dir, 'lcov.info'))) problems.push(`${shard}: no lcov.info, so its coverage would be lost from the merge`);
    } else if (suite === 'ui') {
      ran = new Map();
      const results = path.join(dir, 'results.json');
      if (fs.existsSync(results)) {
        for (const t of playwrightTests(results)) {
          const entry = ran.get(t.id) ?? { tests: 0, failed: 0, skipped: 0 };
          entry.tests += 1;
          if (t.status === 'unexpected') entry.failed += 1;
          if (t.status === 'skipped') entry.skipped += 1;
          ran.set(t.id, entry);
        }
      }
    } else {
      throw new Error(`unknown suite "${suite}"`);
    }
    if (ran.size === 0) problems.push(`${shard}: reports no tests at all`);
    for (const [unit, entry] of ran) {
      ranIn.set(unit, [...(ranIn.get(unit) ?? []), shard]);
      tests += entry.tests;
      if (entry.unreadable) problems.push(`${shard}: cannot read the counts in ${entry.unreadable}`);
      if (entry.failed > 0) problems.push(`${shard}: ${unit} recorded ${entry.failed} failure(s)`);
      // A unit whose every test was skipped ran nothing, however green it looks.
      if (entry.skipped !== undefined && entry.skipped >= entry.tests && !allowSkipped.has(unit)) {
        problems.push(`${shard}: ${unit} skipped every test (tools/ci/all-skipped.txt lists the reviewed exceptions)`);
      }
    }
  }

  if (compiled !== null) {
    // Two independent lists of the integration tests: the source walk that assigned the shards,
    // and javac's output. A class one finds and the other does not is a class sharding can lose.
    const source = new Set(expected);
    const built = new Set(compiled);
    if (built.size === 0) problems.push('the compiled list of IT classes is empty');
    for (const c of [...built].sort()) {
      if (!source.has(c)) problems.push(`compiled as a concrete IT, but the source walk missed it: ${c}`);
      if (!ranIn.has(c)) problems.push(`compiled as a concrete IT, but ran in no shard: ${c}`);
    }
    for (const c of [...source].sort()) {
      if (!built.has(c)) problems.push(`in the source walk, but not compiled as a concrete IT: ${c}`);
    }
  }

  const want = new Set(expected);
  if (want.size === 0) problems.push('the full list of tests is empty');
  for (const unit of [...want].sort()) {
    const where = ranIn.get(unit) ?? [];
    if (where.length === 0) problems.push(`ran in no shard: ${unit}`);
    if (where.length > 1) problems.push(`ran in ${where.length} shards (${where.join(', ')}): ${unit}`);
  }
  for (const unit of [...ranIn.keys()].sort()) {
    if (!want.has(unit)) problems.push(`ran, but is not in the full list: ${unit}`);
  }
  const what = { 'backend-it': 'integration test classes', mobile: 'test files', ui: 'tests' }[suite];
  const summary = `${want.size} ${what} each ran exactly once across ${shardDirs.length} shards (${tests} tests).`;
  return { problems, summary };
}

function expectedFor(suite, shardDirs) {
  if (suite !== 'ui') return units(suite);
  // Playwright's own list of the suite, unsharded, made with the same filters as the run
  // (tools/ui-check.sh --list). It sits beside the shard folders.
  const list = path.join(path.dirname(shardDirs[0] ?? '.'), 'list.json');
  if (!fs.existsSync(list)) throw new Error(`no ${list}: the full test list is needed to check the shards`);
  return playwrightTests(list).map((t) => t.id);
}

// ------------------------------------------------------------------------------------- timings

/**
 * Each unit's seconds, from one run's shard folders: summed within the run, since a unit split
 * across shards (Playwright's --shard did that) took the sum of its parts.
 */
function runTimings(suite, shardDirs) {
  const here = new Map();
  for (const dir of shardDirs) {
    if (suite === 'backend-it') {
      const reports = path.join(dir, 'failsafe-reports');
      for (const file of fs.readdirSync(reports).filter((f) => /^TEST-.+\.xml$/.test(f))) {
        const outer = file.slice('TEST-'.length, -'.xml'.length).split('$')[0];
        const head = fs.readFileSync(path.join(reports, file), 'utf8').match(/<testsuite\b[^>]*>/);
        const time = Number(head?.[0].match(/\btime="([\d.]+)"/)?.[1] ?? 0);
        here.set(outer, (here.get(outer) ?? 0) + time);
      }
    } else if (suite === 'mobile') {
      // A file's span, from its first event to its last: files run concurrently, so this is
      // wall time with neighbours, which is what a shard pays for it.
      const first = new Map();
      const last = new Map();
      const suites = new Map();
      const testSuite = new Map();
      for (const line of fs.readFileSync(path.join(dir, 'tests.json'), 'utf8').split('\n')) {
        if (!line.startsWith('{')) continue;
        const e = JSON.parse(line);
        let unit;
        if (e.type === 'suite') {
          const at = e.suite.path.indexOf('/mobile/test/');
          suites.set(e.suite.id, e.suite.path.slice(at + '/mobile/'.length));
          unit = suites.get(e.suite.id);
        } else if (e.type === 'testStart') {
          testSuite.set(e.test.id, e.test.suiteID);
          unit = suites.get(e.test.suiteID);
        } else if (e.type === 'testDone') {
          unit = suites.get(testSuite.get(e.testID));
        }
        if (!unit) continue;
        if (!first.has(unit)) first.set(unit, e.time);
        last.set(unit, e.time);
      }
      for (const [unit, start] of first) here.set(unit, (last.get(unit) - start) / 1000);
    } else if (suite === 'ui') {
      // Every attempt's duration, retries included, summed per spec file.
      const report = JSON.parse(fs.readFileSync(path.join(dir, 'results.json'), 'utf8'));
      const visit = (node) => {
        for (const spec of node.specs ?? []) {
          for (const test of spec.tests ?? []) {
            const ms = (test.results ?? []).reduce((sum, r) => sum + (r.duration ?? 0), 0);
            here.set(spec.file, (here.get(spec.file) ?? 0) + ms / 1000);
          }
        }
        for (const child of node.suites ?? []) visit(child);
      };
      for (const node of report.suites ?? []) visit(node);
    } else {
      throw new Error(`no timings for suite "${suite}"`);
    }
  }
  return here;
}

/**
 * Several runs, their shard folders separated by `--`: each unit keeps its fastest run. Runners
 * differ by half again in speed, and the slow one is the runner's cost, not the test's.
 */
function timingsFrom(suite, args) {
  const runs = [[]];
  for (const arg of args) {
    if (arg === '--') runs.push([]);
    else runs.at(-1).push(arg);
  }
  const seconds = new Map();
  for (const run of runs.filter((r) => r.length > 0)) {
    for (const [unit, s] of runTimings(suite, run)) seconds.set(unit, Math.min(seconds.get(unit) ?? Infinity, s));
  }
  return [...seconds]
    .sort(([a], [b]) => (a < b ? -1 : 1))
    .map(([unit, s]) => `${s.toFixed(1)}\t${unit}`)
    .join('\n');
}

// ------------------------------------------------------------------------------------ lcov merge

/**
 * Line hits summed per file and line, which is what `flutter test --coverage` itself does across
 * the files of one run. LF and LH are recounted from the merged lines. Any other record type is
 * refused rather than dropped: losing branch or function data silently would weaken the gate.
 */
function mergeLcov(texts) {
  const files = new Map(); // SF -> Map(line -> hits)
  for (const text of texts) {
    let current = null;
    for (const raw of text.split('\n')) {
      const line = raw.trim();
      if (!line) continue;
      if (line.startsWith('SF:')) {
        current = line.slice(3);
        if (!files.has(current)) files.set(current, new Map());
      } else if (line.startsWith('DA:')) {
        if (current === null) throw new Error(`DA before SF: ${line}`);
        const [no, hits] = line.slice(3).split(',');
        const lines = files.get(current);
        lines.set(Number(no), (lines.get(Number(no)) ?? 0) + Number(hits));
      } else if (line === 'end_of_record') {
        current = null;
      } else if (!/^(LF|LH):\d+$/.test(line)) {
        throw new Error(`lcov record this merge does not handle: ${line}`);
      }
    }
  }
  const out = [];
  for (const sf of [...files.keys()].sort()) {
    const lines = [...files.get(sf)].sort(([a], [b]) => a - b);
    out.push(`SF:${sf}`);
    for (const [no, hits] of lines) out.push(`DA:${no},${hits}`);
    out.push(`LF:${lines.length}`, `LH:${lines.filter(([, h]) => h > 0).length}`, 'end_of_record');
  }
  return out.join('\n') + '\n';
}

// -------------------------------------------------------------------------------- needs results

/** Problems with the `needs` context of an aggregate job; empty means every job succeeded. */
function needsProblems(json) {
  let needs;
  try {
    needs = JSON.parse(json ?? '');
  } catch {
    return ['NEEDS is not JSON; pass it as ${{ toJSON(needs) }}'];
  }
  const entries = Object.entries(needs ?? {});
  if (entries.length === 0) return ['NEEDS names no jobs: an aggregate with nothing to check proves nothing'];
  const problems = [];
  for (const [job, value] of entries) {
    const result = value?.result;
    console.log(`  ${job}: ${result}`);
    // Only success counts. A skipped job would make this required check pass for a suite that
    // never ran, and a cancelled one has not run to the end.
    if (result !== 'success') problems.push(`${job} finished as "${result}", not "success"`);
  }
  return problems;
}

// ------------------------------------------------------------------------------------ selfcheck

function selfcheck() {
  let failed = false;
  const ok = (msg) => console.log(`  ok: ${msg}`);
  const bad = (msg) => {
    console.log(`  FAILED: ${msg}`);
    failed = true;
  };
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'shards-selfcheck-'));
  try {
    // 1. Assignment: every unit in exactly one shard, for every shard count, including a unit the
    // timings have never seen.
    for (const suite of ['backend-it', 'mobile', 'ui']) {
      const real = units(suite);
      if (real.length === 0) {
        bad(`${suite}: found no units in the source tree`);
        continue;
      }
      const brandNew = { 'backend-it': 'com.budgetowl.zz.BrandNewIT', mobile: 'test/zz/brand_new_test.dart', ui: 'app/zz-brand-new.spec.ts' }[suite];
      const all = [...real, brandNew];
      const timings = readTimings(suite);
      for (let total = 1; total <= 8; total++) {
        const shards = assign(all, timings, total);
        const seen = shards.flatMap((s) => s.units);
        const dupes = seen.filter((u, i) => seen.indexOf(u) !== i);
        const missing = all.filter((u) => !seen.includes(u));
        if (dupes.length || missing.length || seen.length !== all.length) {
          bad(`${suite} in ${total}: ${missing.length} missing, ${dupes.length} twice`);
        } else if (shards.some((s) => s.units.length === 0)) {
          bad(`${suite} in ${total}: a shard has nothing to run`);
        }
        const again = assign([...all].reverse(), timings, total);
        if (JSON.stringify(again) !== JSON.stringify(shards)) bad(`${suite} in ${total}: not deterministic`);
      }
      ok(`${suite}: ${real.length} units plus a new one, each in exactly one shard of 1..8, deterministically`);
    }

    // 2. The guard passes a complete set and refuses each way of losing a test.
    const fake = ['com.x.AlphaIT', 'com.x.BetaIT', 'com.x.GammaIT'];
    const report = (name, failures = 0, skipped = 0) =>
      `<?xml version="1.0"?>\n<testsuite name="${name}" time="1.5" tests="3" errors="0" skipped="${skipped}" failures="${failures}">\n</testsuite>\n`;
    const backendShard = (name, classes, { exec = true, failures = 0, skippedIn = [] } = {}) => {
      const dir = path.join(tmp, 'b', name);
      fs.mkdirSync(path.join(dir, 'failsafe-reports'), { recursive: true });
      for (const c of classes) {
        const xml = report(c, failures, skippedIn.includes(c) ? 3 : 0);
        fs.writeFileSync(path.join(dir, 'failsafe-reports', `TEST-${c}.xml`), xml);
      }
      if (exec) fs.writeFileSync(path.join(dir, 'jacoco-it.exec'), 'x');
      return dir;
    };
    const cases = [
      ['complete', () => [backendShard('s1', ['com.x.AlphaIT', 'com.x.AlphaIT$Nested']), backendShard('s2', ['com.x.BetaIT', 'com.x.GammaIT'])], null],
      ['a class no shard ran', () => [backendShard('s1', ['com.x.AlphaIT']), backendShard('s2', ['com.x.BetaIT'])], 'ran in no shard: com.x.GammaIT'],
      ['a class two shards ran', () => [backendShard('s1', ['com.x.AlphaIT', 'com.x.GammaIT']), backendShard('s2', ['com.x.BetaIT', 'com.x.GammaIT'])], 'ran in 2 shards'],
      ['a class not in the source', () => [backendShard('s1', [...fake, 'com.x.GoneIT'])], 'not in the full list: com.x.GoneIT'],
      ['a failure', () => [backendShard('s1', fake, { failures: 1 })], 'recorded'],
      ['a shard without coverage data', () => [backendShard('s1', fake, { exec: false })], 'no JaCoCo execution data'],
      ['a shard that ran nothing', () => [backendShard('s1', fake), backendShard('s2', [])], 'reports no tests at all'],
      ['a missing shard folder', () => [backendShard('s1', fake), path.join(tmp, 'b', 'never-downloaded')], 'not a folder'],
      ['a class that skipped every test', () => [backendShard('s1', fake, { skippedIn: ['com.x.BetaIT'] })], 'com.x.BetaIT skipped every test'],
      ['an allowed class that skipped every test', () => [backendShard('s1', fake, { skippedIn: ['com.x.BetaIT'] })], null, { allowSkipped: new Set(['com.x.BetaIT']) }],
      ['every compiled class, each once', () => [backendShard('s1', fake)], null, { compiled: fake }],
      ['a compiled class the source walk missed', () => [backendShard('s1', fake)], 'source walk missed it: com.x.FooIT', { compiled: [...fake, 'com.x.FooIT'] }],
      ['a source class javac did not make concrete', () => [backendShard('s1', fake)], 'not compiled as a concrete IT: com.x.GammaIT', { compiled: ['com.x.AlphaIT', 'com.x.BetaIT'] }],
      ['an empty compiled list', () => [backendShard('s1', fake)], 'compiled list of IT classes is empty', { compiled: [] }],
    ];
    for (const [name, make, expect, options] of cases) {
      fs.rmSync(path.join(tmp, 'b'), { recursive: true, force: true });
      const { problems } = checkShards('backend-it', fake, make(), options);
      if (expect === null) problems.length === 0 ? ok(`backend guard passes: ${name}`) : bad(`backend guard refused ${name}: ${problems.join('; ')}`);
      else if (problems.some((p) => p.includes(expect))) ok(`backend guard refuses ${name}`);
      else bad(`backend guard did not refuse ${name} (wanted "${expect}", got: ${problems.join('; ') || 'nothing'})`);
    }

    const mobileShard = (name, files, { success = true, lcov = true, skipped = false } = {}) => {
      const dir = path.join(tmp, 'm', name);
      fs.mkdirSync(dir, { recursive: true });
      const lines = files.flatMap((f, i) => [
        JSON.stringify({ suite: { id: i, platform: 'vm', path: `/w/budget-app/mobile/${f}` }, type: 'suite' }),
        JSON.stringify({ test: { id: 100 + i, suiteID: i, name: 't' }, type: 'testStart', time: 1 }),
        JSON.stringify({ testID: 100 + i, result: success ? 'success' : 'failure', skipped, hidden: false, type: 'testDone', time: 2 }),
      ]);
      lines.push(JSON.stringify({ success, type: 'done', time: 3 }));
      fs.writeFileSync(path.join(dir, 'tests.json'), lines.join('\n') + '\n');
      if (lcov) fs.writeFileSync(path.join(dir, 'lcov.info'), 'SF:lib/a.dart\nDA:1,1\nend_of_record\n');
      return dir;
    };
    const dart = ['test/a_test.dart', 'test/b_test.dart'];
    const mobileCases = [
      ['complete', () => [mobileShard('s1', ['test/a_test.dart']), mobileShard('s2', ['test/b_test.dart'])], null],
      ['a file no shard ran', () => [mobileShard('s1', ['test/a_test.dart'])], 'ran in no shard: test/b_test.dart'],
      ['a file two shards ran', () => [mobileShard('s1', dart), mobileShard('s2', ['test/b_test.dart'])], 'ran in 2 shards'],
      ['a failed run', () => [mobileShard('s1', dart, { success: false })], 'successful finish'],
      ['a shard without lcov', () => [mobileShard('s1', dart, { lcov: false })], 'no lcov.info'],
      ['a file that skipped every test', () => [mobileShard('s1', dart, { skipped: true })], 'skipped every test'],
    ];
    for (const [name, make, expect] of mobileCases) {
      fs.rmSync(path.join(tmp, 'm'), { recursive: true, force: true });
      const { problems } = checkShards('mobile', dart, make());
      if (expect === null) problems.length === 0 ? ok(`mobile guard passes: ${name}`) : bad(`mobile guard refused ${name}: ${problems.join('; ')}`);
      else if (problems.some((p) => p.includes(expect))) ok(`mobile guard refuses ${name}`);
      else bad(`mobile guard did not refuse ${name} (wanted "${expect}", got: ${problems.join('; ') || 'nothing'})`);
    }

    const pwReport = (tests) => ({
      suites: [{ title: 'a.spec.ts', file: 'a.spec.ts', specs: [], suites: [{ title: 'group', file: 'a.spec.ts', specs: tests.map(([title, status]) => ({ title, file: 'a.spec.ts', line: 1, column: 1, tests: [{ projectName: 'desktop', status }] })) }] }],
    });
    const uiShard = (name, tests) => {
      const dir = path.join(tmp, 'u', name);
      fs.mkdirSync(dir, { recursive: true });
      fs.writeFileSync(path.join(dir, 'results.json'), JSON.stringify(pwReport(tests)));
      return dir;
    };
    const uiCases = [
      ['complete', () => [uiShard('s1', [['one', 'expected']]), uiShard('s2', [['two', 'flaky']])], null],
      ['a test no shard ran', () => [uiShard('s1', [['one', 'expected']])], 'ran in no shard'],
      ['a test two shards ran', () => [uiShard('s1', [['one', 'expected'], ['two', 'expected']]), uiShard('s2', [['two', 'expected']])], 'ran in 2 shards'],
      ['a failed test', () => [uiShard('s1', [['one', 'expected'], ['two', 'unexpected']])], 'recorded'],
      ['a skipped test', () => [uiShard('s1', [['one', 'expected'], ['two', 'skipped']])], 'skipped every test'],
    ];
    const uiExpected = playwrightTests((() => {
      const f = path.join(tmp, 'list.json');
      fs.writeFileSync(f, JSON.stringify(pwReport([['one'], ['two']])));
      return f;
    })()).map((t) => t.id);
    for (const [name, make, expect] of uiCases) {
      fs.rmSync(path.join(tmp, 'u'), { recursive: true, force: true });
      const { problems } = checkShards('ui', uiExpected, make());
      if (expect === null) problems.length === 0 ? ok(`ui guard passes: ${name}`) : bad(`ui guard refused ${name}: ${problems.join('; ')}`);
      else if (problems.some((p) => p.includes(expect))) ok(`ui guard refuses ${name}`);
      else bad(`ui guard did not refuse ${name} (wanted "${expect}", got: ${problems.join('; ') || 'nothing'})`);
    }

    // The two ways of finding ITs: a concrete class whose Javadoc says "abstract class FooIT" is
    // still found by the source walk, and the compiled list reads the class file's own flags.
    const src = path.join(tmp, 'src', 'com', 'x');
    fs.mkdirSync(src, { recursive: true });
    fs.writeFileSync(path.join(src, 'FooIT.java'), 'package com.x;\n\n/** Not an abstract class FooIT: a real one. */\nclass FooIT {}\n');
    fs.writeFileSync(path.join(src, 'BaseIT.java'), 'package com.x;\n\npublic abstract class BaseIT {}\n');
    const walked = backendItUnits(path.join(tmp, 'src'));
    JSON.stringify(walked) === '["com.x.FooIT"]'
      ? ok('the source walk keeps a concrete IT whose Javadoc says "abstract class", and drops an abstract one')
      : bad(`the source walk found ${JSON.stringify(walked)}`);
    const u2 = (n) => Buffer.from([n >> 8, n & 255]);
    const utf8 = (text) => Buffer.concat([Buffer.from([1]), u2(Buffer.byteLength(text)), Buffer.from(text)]);
    const classFile = (internal, flags) => Buffer.concat([
      Buffer.from([0xca, 0xfe, 0xba, 0xbe]), u2(0), u2(65), u2(5),
      utf8(internal), Buffer.from([7]), u2(1), utf8('java/lang/Object'), Buffer.from([7]), u2(3),
      u2(flags), u2(2), u2(4), u2(0), u2(0), u2(0), u2(0),
    ]);
    const classes = path.join(tmp, 'classes', 'com', 'x');
    fs.mkdirSync(classes, { recursive: true });
    fs.writeFileSync(path.join(classes, 'FooIT.class'), classFile('com/x/FooIT', 0x0020));
    fs.writeFileSync(path.join(classes, 'BaseIT.class'), classFile('com/x/BaseIT', 0x0421));
    fs.writeFileSync(path.join(classes, 'ShapeIT.class'), classFile('com/x/ShapeIT', 0x0601));
    fs.writeFileSync(path.join(classes, 'FooIT$NestedIT.class'), classFile('com/x/FooIT$NestedIT', 0x0020));
    const built = compiledIts(path.join(tmp, 'classes'));
    JSON.stringify(built) === '["com.x.FooIT"]'
      ? ok('the compiled list keeps a concrete top-level IT and drops abstract, interface and nested ones')
      : bad(`the compiled list found ${JSON.stringify(built)}`);

    // 3. The lcov merge sums hits per line and recounts, and refuses what it cannot merge.
    const merged = mergeLcov(['SF:lib/a.dart\nDA:1,0\nDA:2,3\nLF:2\nLH:1\nend_of_record\n', 'SF:lib/a.dart\nDA:1,2\nDA:3,0\nLF:2\nLH:1\nend_of_record\nSF:lib/b.dart\nDA:1,0\nLF:1\nLH:0\nend_of_record\n']);
    const want = 'SF:lib/a.dart\nDA:1,2\nDA:2,3\nDA:3,0\nLF:3\nLH:2\nend_of_record\nSF:lib/b.dart\nDA:1,0\nLF:1\nLH:0\nend_of_record\n';
    merged === want ? ok('lcov merge sums each line and recounts LF/LH') : bad(`lcov merge gave:\n${merged}`);
    try {
      mergeLcov(['SF:lib/a.dart\nBRDA:1,0,0,1\nend_of_record\n']);
      bad('lcov merge accepted a branch record it would have dropped');
    } catch {
      ok('lcov merge refuses records it would drop');
    }

    // 4. An aggregate passes only when every needed job succeeded.
    const quiet = console.log;
    console.log = () => {};
    const needsCases = [
      ['all succeeded', '{"a":{"result":"success"},"b":{"result":"success"}}', 0],
      ['one skipped', '{"a":{"result":"success"},"b":{"result":"skipped"}}', 1],
      ['one failed', '{"a":{"result":"failure"}}', 1],
      ['one cancelled', '{"a":{"result":"cancelled"}}', 1],
      ['no jobs', '{}', 1],
      ['not JSON', '', 1],
    ];
    const outcomes = needsCases.map(([, json]) => needsProblems(json).length > 0 ? 1 : 0);
    console.log = quiet;
    needsCases.forEach(([name, , want], i) => (outcomes[i] === want ? ok(`require-success ${want ? 'refuses' : 'passes'}: ${name}`) : bad(`require-success got ${name} wrong`)));
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
  return failed ? 1 : 0;
}

// ------------------------------------------------------------------------------------------ main

function main(argv) {
  const [command, ...args] = argv;
  switch (command) {
    case 'list':
      console.log(units(args[0]).join('\n'));
      return 0;
    case 'pick': {
      const [suite, index, total] = args;
      const { i, n } = shardArgs(index, total);
      const picked = assign(units(suite), readTimings(suite), n)[i - 1].units;
      if (picked.length === 0) throw new Error(`shard ${i} of ${n} has nothing to run; lower the shard count`);
      console.log(picked.join('\n'));
      return 0;
    }
    case 'check': {
      const [suite, ...rest] = args;
      let compiled = null;
      if (rest[0] === '--compiled') {
        compiled = fs.readFileSync(rest[1], 'utf8').split('\n').map((l) => l.trim()).filter(Boolean);
        rest.splice(0, 2);
      }
      if (suite === 'backend-it' && compiled === null) throw new Error('check backend-it needs --compiled <file> (compiled-its)');
      const dirs = rest;
      const { problems, summary } = checkShards(suite, expectedFor(suite, dirs), dirs, { compiled, allowSkipped: allowedAllSkipped() });
      for (const p of problems) console.error(`  ${p}`);
      if (problems.length === 0) console.log(summary);
      return problems.length ? 1 : 0;
    }
    case 'compiled-its': {
      const [testClasses, out] = args;
      if (!testClasses || !out) throw new Error('compiled-its <test-classes> <out>');
      const found = compiledIts(testClasses);
      if (found.length === 0) throw new Error(`no concrete *IT classes under ${testClasses}`);
      fs.writeFileSync(out, found.join('\n') + '\n');
      console.log(`${found.length} concrete IT classes listed in ${out}`);
      return 0;
    }
    case 'timings': {
      const [suite, ...dirs] = args;
      console.log(`# Seconds each unit of the ${suite} suite took in CI, the fastest of the runs given. Only`);
      console.log('# balances the shards: a unit missing here still runs, weighted as the median. Refresh from');
      console.log('# green runs\' shard artifacts, each unit keeping its fastest run (runs apart by --):');
      console.log(`#   node tools/ci/shards.mjs timings ${suite} <run A shards> -- <run B shards> > tools/ci/timings/${suite}.tsv`);
      console.log(timingsFrom(suite, dirs));
      return 0;
    }
    case 'merge-lcov': {
      const [out, ...inputs] = args;
      if (!out || inputs.length === 0) throw new Error('merge-lcov <out> <lcov>...');
      fs.mkdirSync(path.dirname(out), { recursive: true });
      fs.writeFileSync(out, mergeLcov(inputs.map((f) => fs.readFileSync(f, 'utf8'))));
      console.log(`merged ${inputs.length} lcov files into ${out}`);
      return 0;
    }
    case 'require-success': {
      const problems = needsProblems(process.env.NEEDS);
      for (const p of problems) console.error(`::error::${p}`);
      return problems.length ? 1 : 0;
    }
    case '--selfcheck':
      return selfcheck();
    default:
      console.error('usage: see the header of tools/ci/shards.mjs');
      return 2;
  }
}

try {
  process.exitCode = main(process.argv.slice(2));
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
