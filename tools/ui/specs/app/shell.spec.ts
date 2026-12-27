import { expect, test } from '../../helpers/ui-test.js';
import { mockApi } from '../../helpers/mock-api.js';

/**
 * The shell: that the design tokens actually reach the page, that dark mode works rather than
 * merely existing, and that the layout survives a phone. Rendered on the sign-in screen, which is
 * what a signed-out visitor to an already-set-up instance sees.
 */
test.describe('app shell', () => {
  // These tests set the theme themselves and assert the light ground, so they pin a light OS
  // preference even when the suite runs with UI_COLOR_SCHEME=dark.
  test.use({ colorScheme: 'light' });

  test.beforeEach(async ({ page }) => {
    await mockApi(page, { session: 'anonymous' });
  });

  test('renders in the light theme', async ({ page, ui }) => {
    await page.goto('/');

    await expect(page.getByRole('heading', { name: 'Welcome back', level: 1 })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Budget Owl' })).toBeVisible();

    await ui.shot('shell-light');

    expect(await ui.a11y('app shell, light')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('the tokens reach the page rather than sitting in a file', async ({ page }) => {
    await page.goto('/');
    await expect(page.getByRole('heading', { name: 'Welcome back', level: 1 })).toBeVisible();

    // The failure this catches is a stylesheet that never loaded: the page would still render,
    // just unstyled and with the browser default background, and every other assertion here
    // would still pass.
    const ground = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);
    // --bg, direction A's cream (#faf5ec). This spec runs with a light OS preference, so
    // ThemeService picks light.
    expect(ground).toBe('rgb(250, 245, 236)');

    const heading = await page.evaluate(() => {
      const h1 = document.querySelector('h1');
      return h1 ? getComputedStyle(h1).fontFamily : '';
    });
    // Fraunces, the soft cut: headings only (design/README.md, Type).
    expect(heading).toContain('Fraunces');
  });

  test('switches to dark and stays legible', async ({ page, ui }) => {
    await page.goto('/');
    await page.getByRole('button', { name: /dark theme/i }).click();

    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

    const ground = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);
    expect(ground).toBe('rgb(25, 21, 18)'); // #191512 — warm near-black, never grey

    await ui.shot('shell-dark');

    // Contrast is checked here too: a dark theme that passes in light and fails in dark is
    // the normal way dark mode ships broken.
    expect(await ui.a11y('app shell, dark')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('remembers the choice across a reload', async ({ page }) => {
    await page.goto('/');
    await page.getByRole('button', { name: /dark theme/i }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');

    await page.reload();

    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  });
});
