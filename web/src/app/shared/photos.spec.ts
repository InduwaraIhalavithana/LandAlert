import { TestBed } from '@angular/core/testing';
import { I18n } from '../i18n/i18n';
import { PHOTOS, type Photo } from './photo-list';
import { Photos, SECONDS, another } from './photos';
import { Theme } from './theme';

const photo = (name: string, theme: Photo['theme']): Photo => ({
  ...PHOTOS[0],
  theme,
  wide: `${name}.webp`,
  phone: `${name}-phone.webp`,
});
const LIST = [
  ...['a', 'b', 'c'].map((n) => photo(n, 'light')),
  ...['x', 'y', 'z'].map((n) => photo(n, 'dark')),
];

function show(photos: readonly Photo[] = LIST, reduced = false) {
  vi.stubGlobal('matchMedia', () => ({ matches: reduced, addEventListener: () => undefined }));
  const page = TestBed.createComponent(Photos);
  page.componentRef.setInput('photos', photos);
  const root = page.nativeElement as HTMLElement;
  const images = () => [...root.querySelectorAll('img')];
  const settle = () => {
    page.detectChanges();
    TestBed.tick();
    page.detectChanges();
  };
  settle();
  return {
    names: () => images().map((i) => i.getAttribute('src')),
    now: () => root.querySelector('.on')?.getAttribute('src'),
    button: () => root.querySelector('button'),
    load: () => images().forEach((i) => i.dispatchEvent(new Event('load'))),
    fail: () => root.querySelector('.on')?.dispatchEvent(new Event('error')),
    settle,
    wait: (seconds = SECONDS) => {
      vi.advanceTimersByTime(seconds * 1000);
      settle();
      root.querySelector('.on')?.dispatchEvent(new Event('transitionend'));
      settle();
    },
  };
}

describe('the photos behind the heading', () => {
  beforeEach(async () => {
    await TestBed.inject(I18n).start();
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('never picks the same photo twice in a row', () => {
    for (let i = 0; i < 200; i++) expect(another(LIST, LIST[1])).not.toBe(LIST[1]);
    expect(another([LIST[0]], LIST[0])).toBeUndefined();
  });

  it('asks for the second photo only when the first one is there', () => {
    const page = show();
    page.wait(SECONDS * 2);
    expect(page.names()).toHaveLength(1);
    page.load();
    page.settle();
    expect(page.names()).toHaveLength(2);
  });

  it('begins with the photo that theme.js asked for, once', () => {
    const { dataset } = document.documentElement;
    for (const name of ['a', 'b', 'c']) {
      dataset['photo'] = `${name}-phone.webp`;
      expect(show().now()).toBe(`${name}.webp`);
      expect(dataset['photo']).toBeUndefined();
    }
    dataset['photo'] = 'x-phone.webp';
    expect(show().now()).toMatch(/^[abc]\.webp$/);
  });

  it('changes every ten seconds and holds only the photo on show and the next one', () => {
    const page = show();
    page.load();
    page.settle();
    for (let i = 0; i < 20; i++) {
      const before = page.now();
      expect(page.names()).toHaveLength(2);
      page.load();
      page.wait(SECONDS - 1);
      expect(page.now()).toBe(before);
      page.wait(1);
      expect(page.now()).not.toBe(before);
    }
  });

  it('waits when the next photo has not loaded yet', () => {
    const page = show();
    page.load();
    page.settle();
    const before = page.now();
    page.wait();
    expect(page.now()).toBe(before);
    page.load();
    page.wait();
    expect(page.now()).not.toBe(before);
  });

  it('stops and starts again with the button', () => {
    const page = show();
    page.load();
    const before = page.now();
    page.button()?.click();
    page.settle();
    expect(page.button()?.getAttribute('aria-label')).toBe('Change photos again');
    page.wait(SECONDS * 5);
    expect(page.now()).toBe(before);
    page.button()?.click();
    page.settle();
    page.load();
    page.wait();
    expect(page.now()).not.toBe(before);
  });

  it('shows one photo, no button and no change with reduced motion', () => {
    const page = show(LIST, true);
    page.load();
    const before = page.names();
    expect(before).toHaveLength(1);
    expect(page.button()).toBeNull();
    page.wait(SECONDS * 5);
    expect(page.names()).toEqual(before);
  });

  it('uses only the photos of the theme, also after the theme changes', () => {
    const page = show();
    page.load();
    page.settle();
    expect(page.names().join()).toMatch(/^[abc]\.webp,[abc]\.webp$/);
    TestBed.inject(Theme).dark.set(true);
    page.settle();
    page.load();
    page.settle();
    expect(page.names().join()).toMatch(/^[xyz]\.webp,[xyz]\.webp$/);
    TestBed.inject(Theme).dark.set(false);
  });

  it('replaces a photo that does not load', () => {
    const page = show();
    const broken = page.now();
    page.fail();
    page.settle();
    expect(page.now()).toBeTruthy();
    expect(page.names()).not.toContain(broken);
  });
});
