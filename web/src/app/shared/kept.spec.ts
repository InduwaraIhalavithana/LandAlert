import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Account } from '../api/account';
import { Kept, type KeptPost } from './kept';

const NOON = Date.UTC(2026, 11, 26, 12);
const HOUR = 3_600_000;
const post = (more: Partial<KeptPost> = {}): KeptPost => ({
  type: 'FLOOD',
  latitude: 6.9,
  longitude: 79.98,
  at: NOON,
  different: [],
  ...more,
});
const stored = () => localStorage.getItem('not-sent');

describe('the post that was not sent', () => {
  const who = signal<{ email: string } | undefined>({ email: 'person@example.com' });
  const answered = signal(true);
  const open = () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [{ provide: Account, useValue: { who, session: { hasValue: answered } } }],
    });
    const kept = TestBed.inject(Kept);
    TestBed.tick();
    return kept;
  };

  beforeEach(() => {
    vi.useFakeTimers({ now: NOON });
    localStorage.clear();
    who.set({ email: 'person@example.com' });
    answered.set(true);
  });
  afterEach(() => vi.useRealTimers());

  it('is still there after a reload, and gone when such a warning would have ended', () => {
    open().keep(post());
    const kept = open();
    expect(kept.post()).toEqual(post());
    vi.advanceTimersByTime(6 * HOUR - 1);
    expect(kept.post()).toBeDefined();
    vi.advanceTimersByTime(1);
    expect(kept.post()).toBeUndefined();
    expect(stored()).toBeNull();
  });

  it('ends earlier for an accident, also while the site was closed', () => {
    open().keep(post({ type: 'ACCIDENT' }));
    vi.setSystemTime(NOON + 3 * HOUR);
    expect(open().post()).toBeUndefined();
    expect(stored()).toBeNull();
  });

  it('goes when the person signs out, but not while nobody knows who is signed in', () => {
    const kept = open();
    kept.keep(post());
    answered.set(false);
    who.set(undefined);
    TestBed.tick();
    expect(kept.post()).toBeDefined();
    answered.set(true);
    TestBed.tick();
    expect(kept.post()).toBeUndefined();
    expect(stored()).toBeNull();
  });

  it('is stored but not shown while it is being sent', () => {
    const kept = open();
    kept.begin(post());
    expect(kept.post()).toBeUndefined();
    expect(stored()).not.toBeNull();
    kept.left();
    expect(kept.post()).toEqual(post());
  });

  it('is forgotten when the server refuses a first try, and stays after a refused later one', () => {
    const kept = open();
    kept.begin(post());
    kept.refused();
    kept.left();
    expect(kept.post()).toBeUndefined();
    expect(stored()).toBeNull();
    kept.keep(post());
    kept.begin(post());
    kept.refused();
    expect(kept.post()).toBeDefined();
    expect(stored()).not.toBeNull();
  });

  it('has nothing to keep once it arrived', () => {
    const kept = open();
    kept.begin(post());
    kept.drop();
    kept.left();
    expect(kept.post()).toBeUndefined();
  });

  it.each([
    ['not JSON', 'not json {'],
    ['another type', JSON.stringify({ ...post(), type: 'WAR' })],
    ['a type every object has', JSON.stringify({ ...post(), type: 'constructor' })],
    ['no place', JSON.stringify({ ...post(), latitude: 'x' })],
    ['a time to come', JSON.stringify(post({ at: NOON + 1 }))],
    ['wrong ids', JSON.stringify({ ...post(), different: ['1'] })],
    ['wrong earlier ones', JSON.stringify({ ...post(), before: 5 })],
    ['a number', '5'],
  ])('ignores and forgets what is not right: %s', (_what, text) => {
    localStorage.setItem('not-sent', text);
    expect(open().post()).toBeUndefined();
    expect(stored()).toBeNull();
  });
});
