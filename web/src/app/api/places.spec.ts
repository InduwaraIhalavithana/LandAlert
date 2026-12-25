import { type Place, reaches } from './places';
import { metres } from './reports';

const DEGREE = 111_195;
const home = { latitude: 6.9, longitude: 79.98, areas: ['LK-1109'] };
const place = (reach: Place['reach']) => ({ ...home, reach });
const north = (away: number, areas = ['LK-1103']) => ({
  latitude: home.latitude + away / DEGREE,
  longitude: home.longitude,
  areas,
});
const east = (away: number) => ({
  latitude: home.latitude,
  longitude: home.longitude + away / (DEGREE * Math.cos((home.latitude * Math.PI) / 180)),
  areas: ['LK-1103'],
});

describe('which warnings belong to a place', () => {
  it.each(['3', '5', '10'] as const)(
    'counts up to %s km in every direction, no further',
    (reach) => {
      const edge = Number(reach) * 1000;
      for (const to of [north, east]) {
        expect(reaches(place(reach), to(edge - 50))).toBe(true);
        expect(reaches(place(reach), to(edge + 50))).toBe(false);
      }
      expect(reaches(place(reach), north(50 - edge))).toBe(true);
      expect(reaches(place(reach), north(-edge - 50))).toBe(false);
    },
  );

  it('counts a near one in another area, and not a far one in the same area', () => {
    expect(reaches(place('3'), north(1000, ['LK-1103']))).toBe(true);
    expect(reaches(place('3'), north(9000, ['LK-1109']))).toBe(false);
  });

  it('with the whole area only the area matters, also where two overlap', () => {
    expect(reaches(place('AREA'), north(20_000, ['LK-1109']))).toBe(true);
    expect(reaches(place('AREA'), north(100, ['LK-1103']))).toBe(false);
    expect(reaches(place('AREA'), north(100, ['LK-1103', 'LK-1109']))).toBe(true);
    expect(
      reaches({ ...place('AREA'), areas: ['LK-5221', 'LK-5224'] }, north(100, ['LK-5224'])),
    ).toBe(true);
  });

  it('measures the same both ways', () => {
    expect(metres(home, north(2950))).toBeCloseTo(2950, 3);
    expect(metres(home, east(2950))).toBeCloseTo(2950, 3);
    expect(metres(north(700), east(700))).toBeCloseTo(metres(east(700), north(700)), 6);
  });
});
