import type { Problem } from '../api/problem';
import type { Messages } from '../i18n/en';
import type { Spot } from './street-map';

/** A computer without GPS is often wrong by kilometres, which could be another area. */
const EXACT = 1000;

/** Where the device is now. The browser asks the visitor first. What the caller does with it is said on the page. */
export function locate(): Promise<Spot> {
  return new Promise((found, failed) => {
    const no = (text: Problem['text']) => failed({ text } satisfies Problem);
    // Missing on addresses without HTTPS, except on this computer itself.
    if (!('geolocation' in navigator)) return no('hereNoSearch');
    navigator.geolocation.getCurrentPosition(
      ({ coords }) =>
        coords.accuracy > EXACT
          ? no('hereRoughSearch')
          : found([coords.latitude, coords.longitude]),
      () => no('hereNoSearch'),
      { enableHighAccuracy: true, timeout: 15_000, maximumAge: 0 },
    );
  });
}

/** The server's ReportService.NEARBY_METRES: how far someone may be from what they post or vote on. */
export const NEARBY = 2000;

const NEEDED: Partial<Record<keyof Messages, keyof Messages>> = {
  hereNoSearch: 'hereNoPost',
  hereRoughSearch: 'hereRoughPost',
};

/** The same for posting and voting, where nothing else can take the place of the device's location. */
export const locateNear = (): Promise<Spot> =>
  locate().catch((problem: Problem) =>
    Promise.reject({ text: NEEDED[problem.text] ?? problem.text } satisfies Problem),
  );
