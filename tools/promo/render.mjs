// Renders promo.html to video, one frame at a time, so the result is the same on any machine.
//
//   node render.mjs video <fps> <out.mp4>   every frame, piped to ffmpeg
//   node render.mjs stills <t,t,...> <dir>  single frames, for checking a scene
//
// The page exposes window.__seek(seconds); nothing in it runs on a clock.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
// The UI harness owns the Playwright version; this tool borrows it.
const { chromium } = createRequire(path.join(here, '../ui/package.json'))('@playwright/test');

// The same lookup as tools/ui/helpers/browser.ts: a pre-baked Chromium when there is one.
function chromiumExecutable() {
  if (process.env.UI_CHROMIUM_PATH) return process.env.UI_CHROMIUM_PATH;
  const root = process.env.PLAYWRIGHT_BROWSERS_PATH;
  if (!root) return undefined;
  for (const candidate of [`${root}/chromium`, `${root}/chromium/chrome-linux/chrome`, `${root}/chromium-1194/chrome-linux/chrome`]) {
    try {
      if (fs.statSync(candidate).isFile()) return candidate;
    } catch {
      /* keep looking */
    }
  }
  return undefined;
}

const [mode, a, b] = process.argv.slice(2);
if (!['video', 'stills'].includes(mode) || !a || !b) {
  console.error('usage: node render.mjs video <fps> <out.mp4> | stills <t,t,...> <dir>');
  process.exit(2);
}

const browser = await chromium.launch({ executablePath: chromiumExecutable(), args: ['--font-render-hinting=none'] });
const page = await browser.newPage({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 1 });
const problems = [];
page.on('pageerror', (e) => problems.push(e.message));
page.on('console', (m) => { if (m.type() === 'error') problems.push(m.text()); });
await page.goto('file://' + path.join(here, 'promo.html'));
await page.evaluate(() => window.__ready);
if (problems.length) {
  // A missing screenshot draws an empty phone, and a video with one is not worth 19 minutes.
  console.error('promo.html did not load cleanly:\n  ' + problems.join('\n  '));
  await browser.close();
  process.exit(1);
}
const duration = await page.evaluate(() => window.__duration);

if (mode === 'stills') {
  fs.mkdirSync(b, { recursive: true });
  for (const t of a.split(',').map(Number)) {
    await page.evaluate((x) => window.__seek(x), t);
    await page.screenshot({ path: path.join(b, `still-${t.toFixed(2)}.jpg`), type: 'jpeg', quality: 85 });
  }
} else {
  const fps = Number(a);
  const ffmpeg = spawn(
    'ffmpeg',
    ['-y', '-v', 'error', '-f', 'image2pipe', '-framerate', String(fps), '-c:v', 'mjpeg', '-i', '-',
      '-c:v', 'libx264', '-preset', 'slow', '-crf', '17', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', b],
    { stdio: ['pipe', 'inherit', 'inherit'] },
  );
  const frames = Math.round(duration * fps);
  const started = Date.now();
  for (let i = 0; i < frames; i++) {
    await page.evaluate((x) => window.__seek(x), i / fps);
    const frame = await page.screenshot({ type: 'jpeg', quality: 96 });
    if (!ffmpeg.stdin.write(frame)) await new Promise((r) => ffmpeg.stdin.once('drain', r));
    if (i % 300 === 0) console.log(`  frame ${i} of ${frames}, ${Math.round((Date.now() - started) / 1000)}s`);
  }
  ffmpeg.stdin.end();
  const code = await new Promise((r) => ffmpeg.on('close', r));
  if (code !== 0) { await browser.close(); process.exit(code ?? 1); }
  console.log(`  ${frames} frames`);
}
await browser.close();
