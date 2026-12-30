// Renders the app's mark (design/logo/nightjar-mark*.svg) into every icon the web app, Android and
// iOS ship. Run after changing a mark:  cd tools/ui && npx tsx make-icons.ts
// Android's adaptive icon (mipmap-anydpi-v26: drawable/ic_launcher_foreground.xml and
// drawable/ic_launcher_monochrome.xml) is a pair of vectors drawn by hand from the same shapes,
// so it is not generated here.
import { chromium } from 'playwright';
import { chromiumExecutable } from './helpers/browser.js';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const mark = readFileSync(join(root, 'design/logo/nightjar-mark.svg'), 'utf8');
const small = readFileSync(join(root, 'design/logo/nightjar-mark-small.svg'), 'utf8');
// Android before 8 shows the PNG as it is, so it gets the corners iOS and the launchers add.
const rounded = mark.replace(
  '<rect width="512" height="512"',
  '<rect width="512" height="512" rx="112"',
);
if (rounded === mark) throw new Error('nightjar-mark.svg: no 512 background rect to round');
// At 48 px and under the full mark's details blur, so those sizes take the heavier small mark;
// iOS wants it square, without the corners the browser tab's copy carries.
const smallSquare = small.replace(' rx="96"', '');
if (smallSquare === small) throw new Error('nightjar-mark-small.svg: no rounded rect to square');
const SMALL_UP_TO = 48;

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
] as [string, number][]) {
  const art = size <= SMALL_UP_TO ? small : rounded;
  writeFileSync(join(res, `mipmap-${density}`, 'ic_launcher.png'), await png(art, size, true));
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
  writeFileSync(join(iconset, filename), await png(px <= SMALL_UP_TO ? smallSquare : mark, px));
  done.add(filename);
}

await browser.close();
console.log(
  `favicon.ico/.svg, apple-touch-icon, 5 Android mipmaps, ${done.size} iOS icons written`,
);
