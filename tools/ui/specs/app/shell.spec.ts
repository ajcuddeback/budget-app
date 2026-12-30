import { expect, test, type Page } from '../../helpers/ui-test.js';
import { mockApi } from '../../helpers/mock-api.js';
import { mockBank } from '../../helpers/mock-bank.js';

/**
 * The shell (mobile-app.md, "Redesign (A)"): the tokens reach the page, dark mode works, and the
 * places, tabs, redirects, badges, + button and jump bar do what the feature doc says at both
 * widths. A phone-width window has an app bar, a bottom bar and More; a desktop one a sidebar.
 */

const PLACES: ReadonlyArray<[string, string, RegExp]> = [
  ['Home', '/home', /./],
  ['Transactions', '/transactions', /Transactions/],
  ['Budget', '/budget', /^Budget$/],
  ['Accounts', '/accounts', /Accounts/],
  ['Plans', '/goals', /Goals/],
];

const TABS: ReadonlyArray<[string, string, string[]]> = [
  ['/budget', 'Budget', ['This month', 'Bills & income', 'Insights']],
  ['/accounts', 'Accounts', ['Accounts', 'Things you own', 'Net worth']],
  ['/goals', 'Plans', ['Goals', 'Debt plan', 'What if…']],
];

/** Each old address lands where its page now lives, with its query kept. */
const REDIRECTS: ReadonlyArray<[string, RegExp]> = [
  ['/envelopes?period=2026-08', /\/budget\?period=2026-08$/],
  ['/plans', /\/goals$/],
  ['/settings', /\/preferences$/],
  ['/', /\/home$/],
];

/** The demo fixtures describe August 2026, so the browser's clock is pinned there. */
const DEMO_NOW = new Date('2026-08-20T12:00:00Z');

const isPhone = (page: Page) => (page.viewportSize()?.width ?? 0) < 1024;

function main(page: Page) {
  return page.getByRole('navigation', { name: 'Main' });
}

test.describe('app shell, signed out', () => {
  // These tests set the theme themselves and assert the light ground, so they pin a light OS
  // preference even when the suite runs with UI_COLOR_SCHEME=dark.
  test.use({ colorScheme: 'light' });

  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'anonymous' });
  });

  test('renders in the light theme', async ({ page, ui }) => {
    await page.goto('/');

    await expect(page.getByRole('heading', { name: 'Welcome back', level: 1 })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Nightjar Budget' })).toBeVisible();
    await expect(main(page)).toHaveCount(0);

    await ui.shot('shell-light');

    expect(await ui.a11y('app shell, light')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the tokens reach the page rather than sitting in a file', async ({ page }) => {
    await page.goto('/');
    await expect(page.getByRole('heading', { name: 'Welcome back', level: 1 })).toBeVisible();

    // The failure this catches is a stylesheet that never loaded: the page would still render,
    // just unstyled and with the browser default background.
    const ground = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);
    expect(ground).toBe('rgb(250, 245, 236)'); // --bg, direction A's cream (#faf5ec)

    const heading = await page.evaluate(() => {
      const h1 = document.querySelector('h1');
      return h1 ? getComputedStyle(h1).fontFamily : '';
    });
    expect(heading).toContain('Fraunces');
  });

  test('switches to dark, stays legible, and remembers it', async ({ page, ui }) => {
    await page.goto('/');
    await page.getByRole('button', { name: /dark theme/i }).click();

    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    const ground = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);
    expect(ground).toBe('rgb(25, 21, 18)'); // #191512 — warm near-black, never grey

    await ui.shot('shell-dark');
    expect(await ui.a11y('app shell, dark')).toBe(0);
    await ui.noOverflow();

    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
    ui.noErrors();
  });
});

test.describe('app shell, signed in', () => {
  test.beforeEach(async ({ page }) => {
    await page.clock.setFixedTime(DEMO_NOW);
    await mockApi(page);
    await mockBank(page, { connection: 'linked', questions: true, pairs: true });
  });

  /** Opens every place: the sidebar on a desktop, the bottom bar and More on a phone. */
  async function openPlace(page: Page, name: string): Promise<void> {
    if (isPhone(page) && name === 'Plans') {
      await page
        .getByRole('navigation', { name: 'Places' })
        .getByRole('button', { name: 'More' })
        .click();
      await page.getByRole('dialog').getByRole('link', { name, exact: true }).click();
    } else if (isPhone(page)) {
      await page
        .getByRole('navigation', { name: 'Places' })
        .getByRole('link', { name, exact: true })
        .click();
    } else {
      await main(page).getByRole('link', { name, exact: true }).click();
    }
  }

  test('every place opens its page, and says which one you are on', async ({ page, ui }) => {
    await page.goto('/home');

    for (const [name, path, heading] of PLACES) {
      await openPlace(page, name);
      await expect(page).toHaveURL(new RegExp(`${path}$`));
      await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible();
      const bar = isPhone(page)
        ? page.locator('.app-bar-title').getByText(name, { exact: true })
        : main(page).getByRole('link', { name, exact: true });
      if (isPhone(page)) {
        await expect(bar).toBeVisible();
      } else {
        await expect(bar).toHaveAttribute('aria-current', 'page');
      }
    }

    await page.goto('/home');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await ui.shot('shell-home');
    expect(await ui.a11y('shell, signed in')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  for (const [path, place, tabs] of TABS) {
    test(`${place}'s tabs move between its pages`, async ({ page }) => {
      await page.goto(path);
      const strip = page.getByRole('navigation', { name: `${place} pages` });

      await expect(strip.getByRole('link')).toHaveText(tabs);
      await expect(strip.getByRole('link', { name: tabs[0] })).toHaveAttribute(
        'aria-current',
        'page',
      );

      for (const tab of tabs.slice(1)) {
        await strip.getByRole('link', { name: tab }).click();
        await expect(strip.getByRole('link', { name: tab })).toHaveAttribute(
          'aria-current',
          'page',
        );
      }
    });
  }

  test("Settings' tabs list Banks where bank connections are in use, and Admin for the administrator", async ({
    page,
    ui,
  }) => {
    await page.goto('/preferences');
    const strip = page.getByRole('navigation', { name: 'Settings pages' });

    await expect(strip.getByRole('link')).toHaveText([
      'Preferences',
      'Household',
      'Banks',
      'Admin',
    ]);
    await strip.getByRole('link', { name: 'Banks' }).click();
    await expect(page).toHaveURL(/\/bank-connections$/);
    await ui.shot('shell-settings-tabs');
  });

  for (const [from, to] of REDIRECTS) {
    test(`${from} still opens, at its new address`, async ({ page }) => {
      await page.goto(from);

      await expect(page).toHaveURL(to);
    });
  }

  test('Needs you has its own address, and the old one still opens it', async ({ page }) => {
    for (const path of ['/needs-you', '/bank-connections/questions']) {
      await page.goto(path);
      await expect(page.getByRole('heading', { level: 1, name: 'Needs you' })).toBeVisible();
    }
  });

  test('Settings links the pages the sidebar does not list', async ({ page }) => {
    for (const [from, link, to] of [
      // Devices is Review, beside Signed-in devices (authentication-and-households.md, Redesign (A)).
      ['/preferences', 'Review', /\/devices$/],
      ['/preferences', "What's new", /\/whats-new$/],
      ['/household', 'Categories', /\/categories$/],
    ] as const) {
      await page.goto(from);
      await page.getByRole('main').getByRole('link', { name: link, exact: true }).click();
      await expect(page).toHaveURL(to);
    }
  });

  test('every page reached from inside a place still opens', async ({ page }) => {
    for (const [path, heading] of [
      ['/devices', /Devices/],
      ['/categories', /Categories/],
      ['/whats-new', /What's new/],
      ['/import', /Import/],
      ['/check-in', /^Four small steps, then you're done$|^Done for week \d+\.$/],
    ] as const) {
      await page.goto(path);
      await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible();
    }
  });

  test('the Needs you count is the number of questions waiting, in words for a screen reader', async ({
    page,
  }) => {
    await page.goto('/home');
    // Every kind of question is read before the count is final.
    await page.waitForLoadState('networkidle');
    const inbox = isPhone(page)
      ? page.locator('header').getByRole('link', { name: /^Needs you/ })
      : main(page).getByRole('link', { name: /^Needs you/ });

    await expect(inbox).toHaveAccessibleName(/^Needs you, \d+$/);
    const count = Number((await inbox.getAttribute('aria-label'))?.replace(/\D/g, ''));
    expect(count).toBeGreaterThan(0);
    await expect(inbox.getByText(String(count), { exact: true })).toBeVisible();
  });

  test('the check-in carries the day it is due', async ({ page }) => {
    await page.goto('/home');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();

    if (isPhone(page)) {
      // The phone shows it in More.
      await page
        .getByRole('navigation', { name: 'Places' })
        .getByRole('button', { name: 'More' })
        .click();
      await expect(page.getByRole('dialog').getByRole('link', { name: /Check-in/ })).toContainText(
        'Sun',
      );
      return;
    }
    await expect(main(page).getByRole('link', { name: /Check-in/ })).toContainText('Sun');
  });

  test('the look switch flips the theme', async ({ page }) => {
    await page.goto('/home');
    // After the first navigation, which closes More if it is open.
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    if (isPhone(page)) {
      await page
        .getByRole('navigation', { name: 'Places' })
        .getByRole('button', { name: 'More' })
        .click();
    }
    const before = await page.locator('html').getAttribute('data-theme');

    await page
      .getByRole('button', { name: before === 'dark' ? 'Light look' : 'Dark look' })
      .click();

    await expect(page.locator('html')).not.toHaveAttribute('data-theme', before ?? '');
  });

  test('the member menu offers Preferences, Devices and Sign out, and Escape shuts it', async ({
    page,
  }) => {
    await page.goto('/home');
    // After the first navigation, which moves focus to the page.
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    const member = page.getByRole('button', { name: /Rivera|Alex|Owner/ });

    if (isPhone(page)) {
      // On a phone there is no member menu: the same three are in More.
      await expect(member).toBeHidden();
      await page
        .getByRole('navigation', { name: 'Places' })
        .getByRole('button', { name: 'More' })
        .click();
      const more = page.getByRole('dialog');
      await expect(more.getByRole('link', { name: 'Settings' })).toBeVisible();
      await expect(more.getByRole('link', { name: 'Devices' })).toBeVisible();
      await expect(more.getByRole('button', { name: 'Sign out' })).toBeVisible();
      return;
    }

    await member.click();
    await expect(page.locator('#member-menu').getByRole('listitem')).toHaveText([
      'Preferences',
      'Devices',
      'Sign out',
    ]);
    await page.keyboard.press('Escape');
    await expect(page.locator('#member-menu')).toHaveCount(0);
    await expect(member).toBeFocused();
  });

  test('the jump bar is a keyboard path to anywhere', async ({ page, ui }) => {
    await page.goto('/home');
    if (isPhone(page)) {
      // The jump bar is desktop only.
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
      await expect(page.getByRole('button', { name: /Search or jump to/ })).toBeHidden();
      return;
    }
    await expect(main(page)).toBeVisible();

    await page.keyboard.press('Control+k');
    const box = page.getByRole('combobox', { name: 'Search or jump to' });
    await expect(box).toBeFocused();
    await box.fill('debt');
    await ui.shot('shell-jump-bar');
    expect(await ui.a11y('jump bar')).toBe(0);

    await expect(page.getByRole('option').first()).toHaveAttribute('aria-selected', 'true');
    await page.keyboard.press('ArrowDown');
    await page.keyboard.press('ArrowUp');
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/debt-plan$/);

    // Escape closes it and gives focus back.
    await page.getByRole('button', { name: /Search or jump to/ }).click();
    await expect(box).toBeFocused();
    await page.keyboard.press('Escape');
    await expect(box).toHaveCount(0);
    await expect(page.getByRole('button', { name: /Search or jump to/ })).toBeFocused();

    // "/" opens it too, and an action opens its form on its page.
    await page.locator('main').click();
    await page.keyboard.press('/');
    await expect(box).toBeFocused();
    await box.fill('add a bill');
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/bills$/);
    await expect(page.getByRole('dialog')).toBeVisible();
    ui.noErrors();
  });

  test('the + button opens Add spending from Home, Transactions and Budget', async ({
    page,
    ui,
  }) => {
    if (!isPhone(page)) {
      // The + button is on phone-width windows only.
      await page.goto('/home');
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
      await expect(page.getByRole('link', { name: 'Add spending', exact: true })).toBeHidden();
      return;
    }
    for (const path of ['/home', '/transactions', '/budget']) {
      await page.goto(path);
      await expect(page.getByRole('link', { name: 'Add spending', exact: true })).toBeVisible();
    }
    // Accounts' own Add spending pills name their account; the + button is not there.
    await page.goto('/accounts');
    await expect(page.getByRole('link', { name: 'Add spending', exact: true })).toHaveCount(0);

    await page.goto('/home');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await ui.shot('shell-phone-home');
    await page.getByRole('link', { name: 'Add spending', exact: true }).click();
    await expect(page).toHaveURL(/\/transactions$/);
    await expect(page.getByRole('dialog', { name: 'Add spending' })).toBeVisible();
    ui.noErrors();
  });

  test('More lists every place, and closes on a choice', async ({ page, ui }) => {
    await page.goto('/home');
    // After the first navigation, which closes More if it is open: a click before it races.
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    if (!isPhone(page)) {
      // More is the phone-width bar; a wide window lists every place in its sidebar.
      await expect(
        page.getByRole('navigation', { name: 'Places' }).getByRole('button', { name: 'More' }),
      ).toBeHidden();
      return;
    }

    await page
      .getByRole('navigation', { name: 'Places' })
      .getByRole('button', { name: 'More' })
      .click();
    const more = page.getByRole('dialog');
    await expect(more.getByRole('navigation', { name: 'Main' }).getByRole('link')).toHaveText([
      'Home',
      'Transactions',
      'Budget',
      'Accounts',
      'Plans',
      /^Check-in/,
      /^Needs you/,
    ]);
    await ui.shot('shell-phone-more');
    expect(await ui.a11y('More')).toBe(0);

    await more.getByRole('link', { name: 'Settings' }).click();
    await expect(page).toHaveURL(/\/preferences$/);
    await expect(page.getByRole('dialog')).toHaveCount(0);
  });
});

test.describe('app shell, a viewer', () => {
  test('gets no + button and no actions in the jump bar', async ({ page }) => {
    await page.clock.setFixedTime(DEMO_NOW);
    await mockApi(page, { session: 'viewer' });
    await page.goto('/home');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();

    await expect(page.getByRole('link', { name: 'Add spending' })).toHaveCount(0);
    if (!isPhone(page)) {
      await page.keyboard.press('Control+k');
      await expect(page.getByRole('group', { name: 'Jump to' })).toBeVisible();
      await expect(page.getByRole('group', { name: 'Do' })).toHaveCount(0);
    }
  });
});

test.describe("app shell, on a server with Needs you's summary", () => {
  test.beforeEach(async ({ page }) => {
    await page.clock.setFixedTime(DEMO_NOW);
    // Twelve waiting by the server's count; the bank and bill reads would say otherwise.
    await mockApi(page, {
      needsYouSummary: {
        billAsks: 2,
        cardExtraAsks: 0,
        cardPaymentAsks: 0,
        claimAsks: 0,
        heldAsks: 0,
        sameOne: 3,
        pairQuestions: 1,
        paidFromOutside: 0,
        billSuggestions: 5,
        uncategorised: 9,
        total: 12,
      },
    });
  });

  test('the badge is the summary, plus any bill kept by hand that is due', async ({ page }) => {
    const asked: string[] = [];
    page.on('request', (request) => {
      if (request.url().includes('/api/needs-you/summary')) asked.push(request.url());
    });
    await page.goto('/transactions');
    await page.waitForLoadState('networkidle');
    const inbox = isPhone(page)
      ? page.locator('header').getByRole('link', { name: /^Needs you/ })
      : main(page).getByRole('link', { name: /^Needs you/ });

    await expect(inbox).toHaveAccessibleName(/^Needs you, \d+$/);
    const count = Number((await inbox.getAttribute('aria-label'))?.replace(/\D/g, ''));
    // Kind 5 is worked out in the browser from the demo bills, so it adds to the server's 12.
    expect(count).toBeGreaterThanOrEqual(12);
    expect(asked[0]).toContain('today=2026-08-20');
  });
});
