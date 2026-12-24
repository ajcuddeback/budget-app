import { expect, test } from '@playwright/test';
import { CHECK_IN_API } from '../fixtures/check-in-api.generated.js';
import { DEMO_CATEGORIES, DEMO_GOALS } from '../fixtures/demo-data.js';

/**
 * The generated fixtures name one household's things by id, and a page joins them by id: the
 * check-in matches its surplus goal against the goals list to know where that goal is kept. Two
 * generators that each invented an id for the same goal left the check-in's From box blank against
 * the fixtures (#94). This cross-references them, with no app and no browser.
 *
 * Its title starts with "harness" so `tools/ui-check.sh --selfcheck` runs it too.
 */

/** Every value of `key` anywhere in the JSON, and in the request keys (`goalId=...`). */
function idsNamed(source: Record<string, unknown>, key: string): Set<string> {
  const found = new Set<string>();
  for (const [request, response] of Object.entries(source)) {
    for (const match of request.matchAll(new RegExp(`${key}=([\\w-]+)`, 'g'))) found.add(match[1]);
    const walk = (value: unknown): void => {
      if (Array.isArray(value)) {
        value.forEach(walk);
      } else if (value !== null && typeof value === 'object') {
        for (const [name, inner] of Object.entries(value as Record<string, unknown>)) {
          if (name === key && typeof inner === 'string') found.add(inner);
          walk(inner);
        }
      }
    };
    walk(response);
  }
  return found;
}

test('harness fixtures: every goal the check-in names is in the goals list', () => {
  const goals = new Set(DEMO_GOALS.content.map((goal) => goal.id));
  const named = idsNamed(CHECK_IN_API as unknown as Record<string, unknown>, 'goalId');

  expect(named.size, 'the week puts its surplus towards a goal').toBeGreaterThan(0);
  for (const id of named) expect(goals, `goal ${id}`).toContain(id);
});

test('harness fixtures: every category the check-in names is a demo category', () => {
  const categories = new Set(DEMO_CATEGORIES.map((category) => category.id));
  const named = idsNamed(CHECK_IN_API as unknown as Record<string, unknown>, 'categoryId');

  expect(named.size).toBeGreaterThan(0);
  for (const id of named) expect(categories, `category ${id}`).toContain(id);
});
