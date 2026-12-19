// Captures the desktop screens the promo video shows, from the demo household behind the UI
// harness's mock API. Run by tools/promo.sh from tools/ui, so the harness's own Playwright and
// helpers resolve. Never points at anything but the local dev server (ADR-0013).
import { createRequire } from 'node:module';
import path from 'node:path';
import { assertLocalTarget, mockApi } from '../ui/helpers/mock-api.js';
import { chromiumExecutable } from '../ui/helpers/browser.js';

const { chromium } = createRequire(path.join(process.cwd(), 'package.json'))('@playwright/test');

const OUT = process.env.PROMO_RAW;
if (!OUT) throw new Error('PROMO_RAW is not set: run tools/promo.sh');
const BASE = process.env.UI_BASE_URL ?? 'http://localhost:4200';
assertLocalTarget(BASE);

// The fixtures describe August 2026, and Home reads the device's own month.
const NOW = new Date('2026-08-20T12:00:00Z');
const ROUTES = ['home', 'bills', 'transactions', 'envelopes', 'debt-plan', 'goals', 'net-worth', 'insights', 'check-in', 'assets', 'accounts'];

const browser = await chromium.launch({ executablePath: chromiumExecutable() });
let failed = 0;
for (const theme of ['dark', 'light']) {
  const context = await browser.newContext({
    viewport: { width: 1440, height: 900 },
    deviceScaleFactor: 2,
    baseURL: BASE,
    reducedMotion: 'reduce',
  });
  const page = await context.newPage();
  await page.addInitScript((t: string) => localStorage.setItem('budget-owl.theme', t), theme);
  await mockApi(page, { session: 'owner', today: '2026-08-20' });
  await page.clock.setFixedTime(NOW);
  for (const route of ROUTES) {
    try {
      await page.goto('/' + route, { waitUntil: 'networkidle' });
      await page.waitForTimeout(700);
      await page.screenshot({ path: `${OUT}/${route}--${theme}.png`, fullPage: true });
      console.log('captured', route, theme);
    } catch (e) {
      failed++;
      console.error('FAILED', route, theme, String(e).slice(0, 160));
    }
  }
  await context.close();
}
await browser.close();
if (failed) process.exit(1);
