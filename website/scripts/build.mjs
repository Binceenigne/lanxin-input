import { cp, mkdir, readFile, writeFile, rm } from 'node:fs/promises';
import { resolve, relative, isAbsolute } from 'node:path';
const root = resolve(import.meta.dirname, '..');
const out = resolve(root, 'dist');
if(!isAbsolute(out)||relative(root,out)!=='dist')throw Error('Refusing to clean a path outside this Site dist directory');
await rm(out,{recursive:true,force:true});
await mkdir(resolve(out, 'vendor'), { recursive: true });
await cp(resolve(root, 'src'), out, { recursive: true });
await cp(resolve(root, 'public'), out, { recursive: true });
for (const name of ['gsap.min.js', 'ScrollTrigger.min.js']) await cp(resolve(root, 'node_modules/gsap/dist', name), resolve(out, 'vendor', name));
await cp(resolve(root, 'node_modules/@fontsource-variable/manrope/files/manrope-latin-wght-normal.woff2'), resolve(out, 'assets/manrope-latin.woff2'));
await mkdir(resolve(out, 'licenses'), { recursive: true });
const icons = ['arrow-up-right','arrow-down-right','arrow-right','moon','sun','list','x','keyboard','pencil-simple','microphone','chats','pen-nib','magic-wand','translate','arrows-out-simple','sliders-horizontal','sparkle','device-tablet','shield-check','plus'];
let sprite = '<svg xmlns="http://www.w3.org/2000/svg">';
for (const name of icons) {
  const svg = await readFile(resolve(root, 'node_modules/@phosphor-icons/core/assets/regular', name + '.svg'), 'utf8');
  const viewBox = svg.match(/viewBox="([^"]+)"/)[1];
  const body = svg.replace(/^.*?<svg\b[^>]*>/s, '').replace(/<\/svg>\s*$/, '');
  sprite += `<symbol id="${name}" viewBox="${viewBox}">${body}</symbol>`;
}
sprite += '</svg>';
await writeFile(resolve(out, 'assets/icons.svg'), sprite);
await cp(resolve(root, 'node_modules/@fontsource-variable/manrope/LICENSE'), resolve(out, 'licenses/Manrope-OFL.txt'));
await cp(resolve(root, 'node_modules/@phosphor-icons/core/LICENSE'), resolve(out, 'licenses/Phosphor-MIT.txt'));
await writeFile(resolve(out, 'licenses/GSAP.txt'), 'GSAP 3.14.2. Copyright GreenSock. See https://gsap.com/standard-license/ and the copyright headers in the included distribution files.\n');
console.log('Built static landing page: dist/index.html. All fonts, scripts and product images are self-hosted.');
