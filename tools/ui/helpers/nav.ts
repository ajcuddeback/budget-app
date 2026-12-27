import { expect, type Locator, type Page } from '@playwright/test';

/**
 * Where every place is listed (mobile-app.md, "Redesign (A)"): the sidebar from 64 rem, or the
 * drawer the bottom bar's More opens below it, which this opens. Returns the list's container.
 */
export async function openPlaces(page: Page): Promise<Locator> {
  if ((page.viewportSize()?.width ?? 0) >= 1024) {
    return page.locator('aside');
  }
  const drawer = page.getByRole('dialog');
  // The first navigation moves focus to the page; a click before it lands is undone.
  await expect(page.getByRole('heading', { level: 1 }).first()).toBeVisible();
  if (!(await drawer.isVisible())) {
    await page.getByRole('navigation', { name: 'Places' }).getByRole('button', { name: 'More' }).click();
  }
  await expect(drawer).toBeVisible();
  return drawer;
}

/**
 * A page reached from the member's menu (Preferences, Devices, Sign out): behind the member's
 * name on a desktop, listed in More on a phone.
 */
export async function openMemberPage(page: Page, name: string): Promise<void> {
  const places = await openPlaces(page);
  if ((page.viewportSize()?.width ?? 0) >= 1024) {
    await places.locator('#member-button').click();
  }
  await places.getByRole(name === 'Sign out' ? 'button' : 'link', { name, exact: true }).click();
}

/** A place's tab, from anywhere: opens the place, then the tab. */
export async function openTab(page: Page, place: string, tab: string): Promise<void> {
  const places = await openPlaces(page);
  await places.getByRole('link', { name: place, exact: true }).click();
  await page.getByRole('navigation', { name: `${place} pages` }).getByRole('link', { name: tab }).click();
}

/** Flips the look from the place list, as a signed-in member does, and closes More again. */
export async function switchLook(page: Page): Promise<void> {
  const places = await openPlaces(page);
  await places.getByRole('button', { name: /^(Dark|Light) look$/ }).click();
  if ((page.viewportSize()?.width ?? 0) < 1024) {
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toHaveCount(0);
  }
}

/**
 * Admin's *Optional features* start folded (admin-console.md, *Redesign (A)*): opens them, once the
 * page has loaded, and leaves them open if they already are. Returns the toggle.
 */
export async function openOptionalFeatures(page: Page): Promise<Locator> {
  const toggle = page.getByRole('button', { name: /^Optional features/ });
  await expect(toggle).toBeVisible();
  if ((await toggle.getAttribute('aria-expanded')) !== 'true') {
    await toggle.click();
  }
  await expect(toggle).toHaveAttribute('aria-expanded', 'true');
  return toggle;
}
