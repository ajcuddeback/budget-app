// Renders the Budget Owl mark (design/logo/*.svg) into every icon the web app, Android and iOS
// ship. Run after changing a mark:  cd tools/ui && npx tsx make-icons.ts
// Android's adaptive icon (mipmap-anydpi-v26, drawable/ic_launcher_foreground.xml) is a vector
// drawn by hand from the same shapes, so it is not generated here.
import { chromium } from 'playwright';
import { chromiumExecutable } from './helpers/browser.js';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const mark = readFileSync(join(root, 'design/logo/budget-owl-mark.svg'), 'utf8');
const small = readFileSync(join(root, 'design/logo/budget-owl-mark-small.svg'), 'utf8');
const rounded = mark.replace(
  '<rect width="100" height="100"',
  '<rect width="100" height="100" rx="22"',
);

const browser = await chromium.launch({ executablePath: chromiumExecutable() });
const page = await browser.newPage();
async function png(svg: string, size: number, transparent = false): Promise<Buffer> {
  await page.setViewportSize({ width: size, height: size });
  const sized = svg.replace('<svg ', `<svg width="${size}" height="${size}" `);
  await page.setContent(
    `<style>html,body{margin:0;background:transparent}svg{display:block}</style>${sized}`,
  );
  return page.screenshot({
    omitBackground: transparent,
    clip: { x: 0, y: 0, width: size, height: size },
  });
}

// An .ico holding PNG images, which every current browser reads.
function ico(images: { size: number; data: Buffer }[]): Buffer {
  const header = Buffer.alloc(6 + 16 * images.length);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(images.length, 4);
  let offset = header.length;
  images.forEach(({ size, data }, i) => {
    const at = 6 + 16 * i;
    header.writeUInt8(size >= 256 ? 0 : size, at);
    header.writeUInt8(size >= 256 ? 0 : size, at + 1);
    header.writeUInt16LE(1, at + 4);
    header.writeUInt16LE(32, at + 6);
    header.writeUInt32LE(data.length, at + 8);
    header.writeUInt32LE(offset, at + 12);
    offset += data.length;
  });
  return Buffer.concat([header, ...images.map((i) => i.data)]);
}

const web = join(root, 'frontend/public');
const icoImages: { size: number; data: Buffer }[] = [];
for (const size of [16, 32, 48]) icoImages.push({ size, data: await png(small, size, true) });
writeFileSync(join(web, 'favicon.ico'), ico(icoImages));
writeFileSync(join(web, 'favicon.svg'), small);
writeFileSync(join(web, 'apple-touch-icon.png'), await png(mark, 180));

const res = join(root, 'mobile/android/app/src/main/res');
for (const [density, size] of [
  ['mdpi', 48],
  ['hdpi', 72],
  ['xhdpi', 96],
  ['xxhdpi', 144],
  ['xxxhdpi', 192],
]) {
  writeFileSync(join(res, `mipmap-${density}`, 'ic_launcher.png'), await png(rounded, size, true));
}

// iOS draws its own rounded corners, and wants the square full-bleed and opaque.
const iconset = join(root, 'mobile/ios/Runner/Assets.xcassets/AppIcon.appiconset');
const { images } = JSON.parse(readFileSync(join(iconset, 'Contents.json'), 'utf8')) as {
  images: { size: string; scale: string; filename?: string }[];
};
const done = new Set<string>();
for (const { size, scale, filename } of images) {
  if (!filename || done.has(filename)) continue;
  const px = Math.round(parseFloat(size) * parseInt(scale, 10));
  writeFileSync(join(iconset, filename), await png(mark, px));
  done.add(filename);
}

await browser.close();
console.log(
  `favicon.ico/.svg, apple-touch-icon, 5 Android mipmaps, ${done.size} iOS icons written`,
);
