// The wording rule (design/README.md, "Copy"): no on-screen string is longer than LIMIT characters.
//
// Checked: every value of frontend/src/i18n/en.json and mobile/l10n/mobile.en.json, which the web
// and the phone both render. Exempt: a key ending in `.help` (the text behind an ⓘ toggle, which
// is the place for a long explanation) and the keys in ALLOWLIST below.
//
//   node tools/copy-check.mjs              fail on a string over the limit
//   node tools/copy-check.mjs --selfcheck  prove the check refuses a long string and accepts the rest
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

export const LIMIT = 90;

/**
 * Keys allowed to run over LIMIT. Adding to this list needs a reason on the line above the key:
 * legal or safety wording that could not be shortened without changing what it promises. It is not
 * a way to ship a paragraph. A key that is shortened below the limit is reported as stale, so the
 * list only ever shrinks.
 */
export const ALLOWLIST = new Set([
  // Safety disclosure: exactly what an optional integration sends, and to whom. Shortening it
  // would drop a fact the user is deciding on. Belongs to the assets/metals screen.
  'admin.metalPrices.whatIsSent',
  // The same disclosure for investment prices (ADR-0071): what is sent, to whom, and what that
  // tells the provider. Belongs to the admin console.
  'admin.securityPrices.whatIsSent',

  // The rest are on screens another change is rewriting at the same time as #60 (import, the
  // card account page, assets/metals). They were left alone on purpose to avoid editing the same
  // keys twice; that change should shorten them and delete these lines.
  'admin.metalPrices.whenOff',
  'assets.empty.body',
  'assets.field.debtHint',
  'assets.lede',
  'card.addToPlanBody',
  'card.lede',
  'card.undoBody',
  'error.asset-limit-reached',
  'error.import-content-encoding-refused',
  'error.import-file-malformed.binary',
  'error.import-file-malformed.dtd',
  'error.import-file-too-large',
  'error.import-too-many-rows',
  'error.metal-prices-off',
  'import.accountDiffers',
  'import.balanceDiffers',
  'import.charsetHint',
  'import.fileHint',
  'import.historyCounts',
  'import.identicalIntro',
  'import.lede',
  'import.mappingChanged',
  'import.outOfDate',
  'import.reusedIdentifier',
  'import.stale',
  'import.suspectedIntro',
  'import.tooLarge',
  'import.undoBlocked',
  'import.undoMessage',
  'import.unreadableIntro',
  'import.viewerBody',
]);

/** The problems in one flat key/value table. */
export function problems(strings, source, allow = ALLOWLIST, limit = LIMIT) {
  const found = [];
  for (const [key, value] of Object.entries(strings)) {
    if (typeof value !== 'string') continue;
    const over = value.length > limit;
    if (over && !key.endsWith('.help') && !allow.has(key)) {
      found.push(`${source}: "${key}" is ${value.length} characters (limit ${limit}): ${value}`);
    }
    if (!over && allow.has(key) && source.endsWith('en.json')) {
      // A warning, not a failure: whoever shortens a key should delete its line, but a merge of
      // two changes must not fail on the order they landed in.
      console.warn(`note: "${key}" is now short enough; remove it from the allowlist in tools/copy-check.mjs`);
    }
  }
  return found;
}

function flatten(node, prefix = '', out = {}) {
  for (const [key, value] of Object.entries(node)) {
    const full = prefix ? `${prefix}.${key}` : key;
    if (typeof value === 'string') out[full] = value;
    else flatten(value, full, out);
  }
  return out;
}

function selfcheck() {
  const long = 'x'.repeat(LIMIT + 1);
  const cases = [
    [problems({ a: long }, 's').length === 1, 'refuses a string over the limit'],
    [problems({ a: 'x'.repeat(LIMIT) }, 's').length === 0, 'accepts a string at the limit'],
    [problems({ 'a.help': long }, 's').length === 0, 'accepts a long .help string'],
    [problems({ a: long }, 's', new Set(['a'])).length === 0, 'accepts an allowlisted string'],
  ];
  let ok = true;
  for (const [pass, what] of cases) {
    if (!pass) {
      console.error(`selfcheck failed: it does not ${what}`);
      ok = false;
    }
  }
  return ok;
}

const here = dirname(fileURLToPath(import.meta.url));
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  if (process.argv.includes('--selfcheck')) {
    process.exit(selfcheck() ? 0 : 1);
  }
  const read = (path) => flatten(JSON.parse(readFileSync(join(here, '..', path), 'utf8')));
  const found = [
    ...problems(read('frontend/src/i18n/en.json'), 'frontend/src/i18n/en.json'),
    ...problems(read('mobile/l10n/mobile.en.json'), 'mobile/l10n/mobile.en.json'),
  ];
  if (found.length > 0) {
    console.error(found.join('\n'));
    console.error(
      `\n${found.length} string(s) break the copy rule (design/README.md, "Copy"). Shorten them,` +
        ' or move the explanation to a key ending in .help behind an ⓘ toggle.',
    );
    process.exit(1);
  }
}
