// Draws the logo, from this one file, everywhere it is used:
//   web/public/favicon.svg, icon-192.png, icon-512.png   the simple icon (the full logo is too detailed when small)
//   web/src/app/shared/logo.ts                           the full logo on the home page, in the colours of tokens.css
//   docs/logo-light.svg, docs/logo-dark.svg              the full logo in the README
// Run from the project folder, after `npm ci` in web/: node scripts/make_logo.mjs
import { readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('..', import.meta.url));
const web = createRequire(root + 'web/package.json');

// The outline of the island, simplified from fixtures/divisions/dsds.geojson (lk_admin_regions, MIT).
const ISLAND =
  'M-107 -127L-91 -121L-87 -117L-93 -119L-87 -114L-90 -113L-89 -111L-75 -119L-68 -138L-68 -146L-75 -150' +
  'L-75 -156L-62 -165L-75 -176L-74 -178L-57 -170L-50 -164L-41 -165L-46 -173L-63 -182L-59 -175L-79 -183L' +
  '-81 -176L-88 -180L-93 -177L-94 -173L-101 -175L-99 -180L-97 -178L-94 -181L-94 -178L-91 -179L-96 -185L' +
  '-94 -193L-77 -199L-55 -200L-44 -184L1 -146L17 -114L42 -82L45 -70L43 -69L43 -73L40 -72L40 -63L48 -62L' +
  '48 -66L52 -68L56 -65L68 -19L73 -14L75 -14L78 0L90 10L99 25L102 40L101 42L104 44L107 53L108 84L103 11' +
  '0L91 136L53 167L1 183L-8 191L-21 195L-56 186L-68 177L-74 168L-83 140L-82 135L-96 94L-98 93L-98 90L-9' +
  '3 88L-99 65L-96 58L-101 31L-101 12L-111 -36L-107 -39L-103 -53L-101 -54L-104 -44L-101 -43L-102 -39L-1' +
  '06 -35L-102 -34L-107 -28L-104 -22L-105 -15L-99 -13L-97 -17L-101 -24L-97 -29L-101 -39L-97 -45L-93 -69' +
  'L-88 -71L-84 -88L-89 -98L-88 -106L-98 -119L-112 -124ZM-115 -169L-113 -172L-107 -170L-107 -165L-110 -' +
  '164ZM-101 -71L-102 -65L-99 -61L-99 -56L-103 -66Z';
const ISLAND_SMALL =
  'M-112 -124L-91 -121L-89 -111L-75 -119L-68 -146L-75 -156L-62 -165L-75 -176L-74 -178L-41 -165L-46 -173' +
  'L-63 -182L-59 -175L-79 -183L-81 -176L-101 -175L-91 -179L-96 -185L-94 -193L-55 -200L1 -146L42 -82L40 ' +
  '-63L56 -65L68 -19L99 25L108 84L91 136L53 167L-21 195L-56 186L-74 168L-98 93L-93 88L-99 65L-96 58L-11' +
  '1 -36L-107 -39L-103 -53L-101 -54L-102 -34L-107 -28L-99 -13L-101 -39L-84 -88L-88 -106Z';
// The four parts of the boat, left to right: flood, cyclone, storm, landslide.
const PARTS = [
  'M50.9 134.1L37.0 136.9L25.2 140.4L16.0 144.8L10.0 150.0L16.0 156.4L25.2 161.8L37.0 166.2L50.9 169.6L53.1 169.9L55.2 133.5Z',
  'M82.9 130.9L66.4 132.1L57.2 133.3L55.1 170.3L66.4 172.0L82.9 173.5L99.2 174.0L99.8 130.5Z',
  'M133.6 132.1L117.1 130.9L101.8 130.5L101.2 174.0L117.1 173.5L133.6 172.0L146.1 170.1L144.6 133.5Z',
  'M149.1 169.6L163.0 166.2L174.8 161.8L184.0 156.4L190.0 150.0L184.0 144.8L174.8 140.4L163.0 136.9L149.1 134.1L146.6 133.8L148.1 169.7Z',
];

const f1 = (n) => +n.toFixed(1);
function waves(cx, cy, radii, degrees) {
  const a = (degrees * Math.PI) / 180;
  return radii.map((r) => {
    const x = r * Math.cos(a);
    const y = r * Math.sin(a);
    return [1, -1]
      .map((s) => `M${f1(cx + s * x)} ${f1(cy - y)}A${r} ${r} 0 0 ${s > 0 ? 1 : 0} ${f1(cx + s * x)} ${f1(cy + y)}`)
      .join('');
  });
}
const sign = (place, c) =>
  `<g transform="${place}"><path d="M0-27 29 23H-29Z" fill="${c.edge}" stroke="${c.edge}" stroke-width="13" stroke-linejoin="round"/>` +
  `<path d="M0-22 24.500 20.500H-24.500Z" fill="${c.sign}" stroke="${c.sign}" stroke-width="2.500" stroke-linejoin="round"/>` +
  `<path d="M-4-9h8l-2 17h-4Z" fill="${c.mark}" stroke="${c.mark}" stroke-width="2" stroke-linejoin="round"/>` +
  `<circle cy="14.500" r="3.800" fill="${c.mark}"/></g>`;
const line = (d, width) => `<path d="${d}" stroke-width="${width}"/>`;
const HAZARDS = [
  `<g fill="none" stroke="#fff" stroke-linecap="round" transform="translate(36 151) scale(.86)">${line('M-12-5c3-3 5-3 8 0s5 3 8 0 5-3 8 0M-12 3c3-3 5-3 8 0s5 3 8 0 5-3 8 0M-9 10.500c2-2 4-2 6 0s4 2 6 0 4-2 6 0', 3.4)}</g>`,
  `<g fill="none" stroke="#fff" stroke-linecap="round" transform="translate(79 154) scale(1.050)"><circle r="5" stroke-width="4.200"/>${line('M-6.200-1C-6-8 0-12 9-12M6.200 1C6 8 0 12-9 12M1.500-6.200C6-6 11-3 12 3M-1.500 6.200C-6 6-11 3-12-3', 2.6)}</g>`,
  `<g fill="#fff" transform="translate(122 154) scale(1.050)"><path d="M-7 1a5 5 0 0 1 .5-10 7 7 0 0 1 13-1A5.500 5.500 0 0 1 7.500 1H4l1-3-7 3Z"/><path d="M2-1-5 7h4l-2.500 6L6 4.500H1.500L4-1Z"/></g>`,
  `<g fill="#fff" transform="translate(164 150) scale(.82)"><path d="M-13 11V-9c0-2 2-3 3.500-1.500L11 11Z"/><circle cx="1" cy="-7" r="3.200"/><circle cx="8" r="3.700"/></g>`,
];

const logo = (c) =>
  `<path d="M26 132A80 80 0 0 1 62 21M112 10A80 80 0 0 1 174 132" fill="none" stroke="${c.lead}" stroke-width="7" stroke-linecap="round"/>` +
  `<path transform="translate(101 80) scale(.365)" d="${ISLAND}" fill="${c.lead}"/>` +
  waves(100, 86, [52, 62, 72], 20)
    .map((d, i) => `<path class="wave w${i + 1}" d="${d}" fill="none" stroke="${c.wave}" stroke-width="5" stroke-linecap="round"/>`)
    .join('') +
  sign('translate(100 92) scale(.82)', c) +
  // The gap around the boat has the colour of the page behind it.
  `<path d="M10 150C30 124 170 124 190 150 170 182 30 182 10 150Z" fill="${c.page}" stroke="${c.page}" stroke-width="8"/>` +
  PARTS.map((d, i) => `<path d="${d}" fill="${c.parts[i]}"/>`).join('') +
  HAZARDS.join('') +
  `<path d="M9 159C32 190 168 190 191 159 172 206 28 206 9 159Z" fill="${c.lead}"/>`;

const NAVY = '#0b3a78';
const TURQUOISE = '#4cc9e8';
const small = { edge: NAVY, sign: TURQUOISE, mark: '#062347' };
const icon = (inside) =>
  `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect width="64" height="64" rx="15" fill="${NAVY}"/>${inside}</svg>\n`;
const favicon = icon(
  `<path transform="translate(33 31) scale(.142)" d="${ISLAND_SMALL}" fill="#fff"/>` + sign('translate(32 36) scale(.66)', small),
);
const appIcon = icon(
  `<path d="${waves(32, 33, [24], 42)[0]}" fill="none" stroke="${TURQUOISE}" stroke-width="3.800" stroke-linecap="round"/>` +
    `<path transform="translate(33 31) scale(.128)" d="${ISLAND_SMALL}" fill="#fff"/>` +
    sign('translate(32.500 36) scale(.46)', small),
);

const file = (path, text) => writeFileSync(root + path, text);
file('web/public/favicon.svg', favicon);
const svg = (c) => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 200">${logo(c)}</svg>\n`;
file('docs/logo-light.svg', svg({ lead: NAVY, wave: '#1a9cc0', edge: TURQUOISE, sign: '#fff', mark: NAVY, page: '#fff', parts: [NAVY, '#11588f', '#0f7196', '#0a7f9f'] }));
file('docs/logo-dark.svg', svg({ lead: '#8cc4ee', wave: TURQUOISE, edge: '#062347', sign: TURQUOISE, mark: '#062347', page: '#0d1117', parts: ['#1a5aa3', '#176c9f', '#137894', '#0d7f8f'] }));

const names = ['lead', 'wave', 'edge', 'sign', 'mark'];
const inPage = { ...Object.fromEntries(names.map((n) => [n, `var(--logo-${n})`])), page: 'var(--page)', parts: [1, 2, 3, 4].map((n) => `var(--logo-part${n})`) };
const source = `import { Component } from '@angular/core';

/** The full logo, in the colours of tokens.css. Made by scripts/make_logo.mjs: change it there. */
@Component({
  selector: 'app-logo',
  template: \`<svg class="logo" viewBox="0 0 200 200" aria-hidden="true">${logo(inPage)}</svg>\`,
})
export class Logo {}
`;
const prettier = web('prettier');
const options = await prettier.resolveConfig(root + 'web/src/app/shared/logo.ts');
file('web/src/app/shared/logo.ts', await prettier.format(source, { ...options, parser: 'typescript' }));

const browser = await web('@playwright/test').chromium.launch({ channel: process.env.CI ? undefined : 'chrome' });
const page = await browser.newPage();
for (const size of [192, 512]) {
  await page.setViewportSize({ width: size, height: size });
  await page.setContent(`<style>body{margin:0}svg{display:block}</style>${appIcon}`);
  writeFileSync(`${root}web/public/icon-${size}.png`, await page.screenshot({ omitBackground: true }));
}
await browser.close();
console.log('Logo files written.');
