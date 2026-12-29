import { DEMO_CALENDAR_TOKEN } from '../../fixtures/demo-data.js';
import { mockApi } from '../../helpers/mock-api.js';
import { expect, test } from '../../helpers/ui-test.js';
import { openOptionalFeatures } from '../../helpers/nav.js';

/** Preferences → Calendar link, and Admin → Calendar links (#153, calendar-feed.md, ADR-0075). */
test.describe('calendar link', () => {
  test('a member makes a link, sees it once, and copies it', async ({ page, ui }) => {
    const calls = await mockApi(page, { session: 'viewer' });
    await page.goto('/preferences/calendar');

    const card = page.getByRole('region', { name: 'Calendar link' });
    await expect(card.getByText('Anyone who has the link can see what it shows')).toBeVisible();
    await card.scrollIntoViewIfNeeded();
    await ui.shot('calendar-link-none');
    expect(await ui.a11y('calendar link, none')).toBe(0);

    await card.getByRole('button', { name: 'Make a calendar link' }).click();

    const link = card.getByLabel('Your calendar link');
    await expect(link).toHaveValue(new RegExp(`/cal/${DEMO_CALENDAR_TOKEN}\\.ics$`));
    const post = calls.find((c) => c.method === 'POST' && c.path === '/api/calendar-feeds');
    expect(post?.body).toEqual({ includeAmounts: false });
    await expect(card.getByText('Google Calendar')).toBeVisible();
    await card.scrollIntoViewIfNeeded();
    await ui.shot('calendar-link-made');
    expect(await ui.a11y('calendar link, made')).toBe(0);
    await ui.noOverflow();
    ui.noErrors();
  });

  test('an existing link shows its dates, and turning it off asks first', async ({ page, ui }) => {
    const calls = await mockApi(page, {
      session: 'owner',
      calendarFeed: {
        id: 'cal-0001',
        createdAt: '2026-08-01T09:00:00Z',
        lastUsedAt: '2026-08-14T06:00:00Z',
        includeAmounts: true,
      },
    });
    await page.goto('/preferences/calendar');
    const card = page.getByRole('region', { name: 'Calendar link' });
    await expect(card.getByText('Shown in titles')).toBeVisible();
    await card.scrollIntoViewIfNeeded();
    await ui.shot('calendar-link-existing');

    await card.getByRole('button', { name: 'Turn off link' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toContainText('Calendars using it stop updating');
    await ui.shot('calendar-link-turn-off');
    await dialog.getByRole('button', { name: 'Turn off link' }).click();

    await expect(card.getByText('Your calendar link is off.')).toBeVisible();
    expect(
      calls.some((c) => c.method === 'DELETE' && c.path === '/api/calendar-feeds/cal-0001'),
    ).toBe(true);
  });

  test('says when the administrator has not turned links on', async ({ page, ui }) => {
    await mockApi(page, { session: 'member', adminSettings: { calendarFeedsEnabled: false } });
    await page.goto('/preferences/calendar');

    const card = page.getByRole('region', { name: 'Calendar link' });
    await expect(card.getByText('hasn’t turned calendar links on')).toBeVisible();
    await expect(card.getByRole('button')).toHaveCount(0);
    await card.scrollIntoViewIfNeeded();
    await ui.shot('calendar-link-off');
  });

  test('the administrator turns calendar links off, which ends every link', async ({
    page,
    ui,
  }) => {
    const calls = await mockApi(page, { session: 'owner' });
    await page.goto('/admin');
    await openOptionalFeatures(page);

    const section = page.getByRole('region', { name: 'Calendar links' });
    await expect(section.getByText('ends every link for good')).toBeVisible();
    await section.scrollIntoViewIfNeeded();
    await ui.shot('admin-calendar-links');

    await section.getByRole('button', { name: 'Turn off calendar links' }).click();

    await expect(section.getByText('Every link has stopped working')).toBeVisible();
    const patch = calls.find((c) => c.method === 'PATCH' && c.path === '/api/admin/settings');
    expect(patch?.body).toMatchObject({ calendarFeedsEnabled: false });
  });
});
