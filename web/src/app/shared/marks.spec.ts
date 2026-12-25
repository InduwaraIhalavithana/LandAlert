import type { Report } from '../api/reports';
import { gather } from './marks';

const AREAS = [
  { code: 'A', x: 0, y: 0 },
  { code: 'B', x: 10, y: 0 },
  { code: 'C', x: 100, y: 0 },
];
const report = (areas: string[], more: Partial<Report> = {}) =>
  ({ areas, state: 'NEW', sample: false, ...more }) as Report;

describe('the marks on the map', () => {
  it('puts areas that lie close together in one mark, where most warnings are', () => {
    const marks = gather([report(['A']), report(['B']), report(['B']), report(['C'])], AREAS, 27);
    expect(marks.map((m) => [m.x, m.count, m.areas])).toEqual([
      [10, 3, ['B', 'A']],
      [100, 1, ['C']],
    ]);
  });

  it('counts a warning in two areas once', () => {
    const marks = gather([report(['A', 'C'])], AREAS, 27);
    expect(marks.map((m) => m.count)).toEqual([1]);
  });

  it('says when one is confirmed, and how many are samples', () => {
    const [near, far] = gather(
      [report(['A'], { sample: true }), report(['B'], { state: 'CONFIRMED' }), report(['C'])],
      AREAS,
      27,
    );
    expect(near).toMatchObject({ count: 2, confirmed: true, samples: 1 });
    expect(far).toMatchObject({ count: 1, confirmed: false, samples: 0 });
  });

  it('leaves out an area that is not on the map', () => {
    expect(gather([report(['X'])], AREAS, 27)).toEqual([]);
  });
});
