import { type HttpClient, httpResource } from '@angular/common/http';
import type { Division } from './divisions';
import { type Report, metres } from './reports';
import type { components } from './schema';

type Schemas = components['schemas'];
export type Reach = '3' | '5' | '10' | 'AREA';
export type Place = Omit<Required<Schemas['Place']>, 'reach' | 'off'> & {
  reach: Reach;
  off: Report['type'][];
};
export type NewPlace = Schemas['NewPlace'];

export const REACHES: readonly Reach[] = ['3', '5', '10', 'AREA'];
/** The server's limit, PlaceService.MAX_PLACES. */
export const MOST_PLACES = 5;

const URL = '/api/v1/me/places';

/** The places of the person signed in. With another person, or nobody, the old list is gone at once. */
export function placesResource(who: () => string | undefined) {
  return httpResource<Place[]>(() => (who() ? { url: URL } : undefined));
}

export const addPlace = (http: HttpClient, place: NewPlace) => http.post<Place>(URL, place);
/** `off`: the types that send no alert for it. */
export const changePlace = (
  http: HttpClient,
  id: number,
  name: string,
  reach: Reach,
  off: readonly string[],
) => http.put<Place>(`${URL}/${id}`, { name, reach, off });
export const deletePlace = (http: HttpClient, id: number) => http.delete(`${URL}/${id}`);

/** Whether a warning is near enough to a place, or in its area. Measured from what is saved of the place, which is rounded to about 1 km. */
export function reaches(
  place: Pick<Place, 'reach' | 'areas' | 'latitude' | 'longitude'>,
  report: Pick<Report, 'areas' | 'latitude' | 'longitude'>,
): boolean {
  if (place.reach === 'AREA') return report.areas.some((code) => place.areas.includes(code));
  return metres(place, report) <= Number(place.reach) * 1000;
}

/** A spot well inside each area, for choosing one without a map: latitude, longitude. Made and checked by SpotsTest.java. */
export type Spots = Record<Division['code'], [number, number]>;

/** The server keeps places rounded to two decimals, so this tells whether a place may have come from the list of areas. */
export function isMiddle(place: Place, spots: Spots): boolean {
  return place.areas.some((code) => {
    const spot = spots[code];
    return (
      !!spot &&
      Math.abs(spot[0] - place.latitude) < 0.0051 &&
      Math.abs(spot[1] - place.longitude) < 0.0051
    );
  });
}
