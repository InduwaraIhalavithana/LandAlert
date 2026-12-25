import type { Problem } from '../api/problem';
import type { Spot } from './street-map';

/** A computer without GPS is often wrong by kilometres, which could be another area. */
const EXACT = 1000;

/** Where the device is now. The browser asks the visitor first. Nothing is kept or sent until the place is saved. */
export function locate(): Promise<Spot> {
  return new Promise((found, failed) => {
    const no = (text: Problem['text']) => failed({ text } satisfies Problem);
    // Missing on addresses without HTTPS, except on this computer itself.
    if (!('geolocation' in navigator)) return no('hereNo');
    navigator.geolocation.getCurrentPosition(
      ({ coords }) =>
        coords.accuracy > EXACT ? no('hereRough') : found([coords.latitude, coords.longitude]),
      () => no('hereNo'),
      { enableHighAccuracy: true, timeout: 15_000, maximumAge: 0 },
    );
  });
}
