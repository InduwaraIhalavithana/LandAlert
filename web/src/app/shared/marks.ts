import type { Report } from '../api/reports';

/** One mark on the island map. */
export interface Mark {
  key: string;
  x: number;
  y: number;
  areas: string[];
  count: number;
  /** At least one of them is confirmed. */
  confirmed: boolean;
  /** How many of them are made up. */
  samples: number;
}

/** Puts the warnings of each area at its middle, and areas closer than `apart` together in one mark. A warning in two areas is counted once. */
export function gather(
  reports: readonly Report[],
  areas: readonly { code: string; x: number; y: number }[],
  apart: number,
): Mark[] {
  const spots = new Map(areas.map((a) => [a.code, a]));
  const byArea = new Map<string, Report[]>();
  for (const report of reports) {
    const code = report.areas.find((a) => spots.has(a));
    if (!code) continue;
    const there = byArea.get(code);
    if (there) there.push(report);
    else byArea.set(code, [report]);
  }
  const groups: { x: number; y: number; areas: string[]; reports: Report[] }[] = [];
  // The area with the most warnings first: the others join it, so a mark does not lie between two towns.
  for (const [code, there] of [...byArea].sort(
    (a, b) => b[1].length - a[1].length || a[0].localeCompare(b[0]),
  )) {
    const spot = spots.get(code);
    if (!spot) continue;
    const near = groups.find((g) => Math.hypot(g.x - spot.x, g.y - spot.y) < apart);
    if (near) {
      near.areas.push(code);
      near.reports.push(...there);
    } else groups.push({ x: spot.x, y: spot.y, areas: [code], reports: [...there] });
  }
  return groups.map((g) => ({
    key: g.areas[0] ?? '',
    x: g.x,
    y: g.y,
    areas: g.areas,
    count: g.reports.length,
    confirmed: g.reports.some((r) => r.state === 'CONFIRMED'),
    samples: g.reports.filter((r) => r.sample).length,
  }));
}
