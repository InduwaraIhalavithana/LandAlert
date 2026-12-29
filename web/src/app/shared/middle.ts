import type { HttpClient } from '@angular/common/http';
import { type Observable, map, timeout } from 'rxjs';
import type { Spot } from './street-map';

/** scripts/make_map.py says these: the edges of the island and how many units of map.json are one degree. */
const [WEST, NORTH] = [79.521433, 9.835863];
const [ACROSS, DOWN] = [169.663993, 171.280253];

/** The middle of an area, as exact as our small map: about half a kilometre. */
export const middleOf = (http: HttpClient, code: string): Observable<Spot | undefined> =>
  http.get<Record<string, [number, number, string]>>('/map.json').pipe(
    timeout(5000),
    map((areas) => {
      const area = areas[code];
      return area && [NORTH - area[1] / DOWN, WEST + area[0] / ACROSS];
    }),
  );
