/**
 * Runs at the end of `npm run build`. Without it a page asks for its files one after the other: main script, language, page, shared parts,
 * warnings. theme.js runs first, so it gets the names of the files here and asks for all of them at once.
 */
import { readFileSync, writeFileSync } from 'node:fs';

const { outputs } = JSON.parse(readFileSync('dist/web/browser-stats.json', 'utf8'));
const names = Object.keys(outputs);
const main = names.find((f) => /^main-.*\.js$/.test(f));

/** The file a source is in, and every file that one needs. */
function files(source) {
  const first = names.find(
    (f) => f !== main && f.endsWith('.js') && source in (outputs[f].inputs ?? {}),
  );
  if (!first) throw new Error(`early-files: no file holds ${source}`);
  const all = new Set([first]);
  for (const file of all)
    for (const { path, kind } of outputs[file].imports)
      if (kind === 'import-statement' && path !== main && path in outputs) all.add(path);
  return [...all];
}

/** The photos of a theme as [wide, phone], from the list the home page uses. */
const list = readFileSync('src/app/shared/photo-list.ts', 'utf8');
function photos(theme) {
  const built = (name) => {
    const [, picture] = list.match(new RegExp(`import ${name} from '.*/(.+)\\.webp'`)) ?? [];
    const file = names.find((f) => f.replace(/-[A-Z0-9]{8}\.webp$/, '') === `media/${picture}`);
    if (!file) throw new Error(`early-files: no photo ${name}`);
    return file;
  };
  const found = [
    ...list.matchAll(new RegExp(`theme: '${theme}',\\s*wide: (\\w+),\\s*phone: (\\w+)`, 'g')),
  ];
  if (!found.length) throw new Error(`early-files: no ${theme} photos`);
  return found.map(([, wide, phone]) => [built(wide), built(phone)]);
}

const early = {
  en: files('src/app/i18n/en.ts'),
  si: files('src/app/i18n/si.ts'),
  ta: files('src/app/i18n/ta.ts'),
  home: files('src/app/pages/home.ts'),
  warnings: files('src/app/pages/warnings.ts'),
  warning: files('src/app/pages/warning.ts'),
  light: photos('light'),
  dark: photos('dark'),
};

const script = 'dist/web/browser/theme.js';
const text = readFileSync(script, 'utf8');
const place = 'var early = null;';
if (text.split(place).length !== 2) throw new Error(`early-files: "${place}" is not in theme.js`);
writeFileSync(
  script,
  text.replace(place, () => `var early = ${JSON.stringify(early)};`),
);
