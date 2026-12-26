import type { Report } from '../api/reports';
import type { Messages } from '../i18n/en';

type Key = keyof Messages;

export type CallNumber = '117' | '119' | '1990' | '110';

/** Each type of warning: its icon, its name, what to do, and who to call. In the order of the home page. */
export const KINDS: Record<
  Report['type'],
  { icon: string; name: Key; advice: Key; calls: readonly CallNumber[] }
> = {
  FLOOD: { icon: 'wave', name: 'typeFlood', advice: 'doFlood', calls: ['117'] },
  LANDSLIDE: { icon: 'slope', name: 'typeLandslide', advice: 'doLandslide', calls: ['117'] },
  ROAD: { icon: 'road', name: 'typeRoad', advice: 'doRoad', calls: ['119'] },
  ACCIDENT: { icon: 'car', name: 'typeAccident', advice: 'doAccident', calls: ['1990', '119'] },
  TREE: { icon: 'tree', name: 'typeTree', advice: 'doTree', calls: ['117'] },
  BUILDING: { icon: 'building', name: 'typeBuilding', advice: 'doBuilding', calls: ['117', '110'] },
  POWER: { icon: 'power', name: 'typePower', advice: 'doPower', calls: ['117'] },
};

/** Always a word and an icon, never colour alone. */
export function stateOf(report: Pick<Report, 'state' | 'type' | 'confirmations'>): {
  icon: string;
  name: Key;
  text: Key;
} {
  switch (report.state) {
    case 'NEW':
      return { icon: 'person', name: 'stateNew', text: 'stateNewText' };
    case 'CONFIRMED':
      return {
        icon: 'people',
        name: 'stateConfirmed',
        // It stays confirmed when people change their vote, but the number beside it goes down.
        text: report.confirmations < 3 ? 'stateConfirmedLess' : 'stateConfirmedText',
      };
    case 'DISPUTED':
      return { icon: 'help', name: 'stateDisputed', text: 'stateDisputedText' };
    case 'CLEARED':
      return {
        icon: 'check',
        name:
          report.type === 'POWER'
            ? 'powerBack'
            : report.type === 'ROAD' || report.type === 'ACCIDENT'
              ? 'roadClear'
              : 'stateCleared',
        text: 'stateClearedText',
      };
  }
}

/** How long each type lasts without a confirmation: the numbers of the table report_type. */
export const HOURS: Record<Report['type'], number> = {
  FLOOD: 6,
  LANDSLIDE: 6,
  ROAD: 6,
  ACCIDENT: 3,
  TREE: 6,
  BUILDING: 6,
  POWER: 3,
};

/** The name of the button that says it is over. */
export const overOf = (type: Report['type']): Key =>
  type === 'POWER'
    ? 'powerBack'
    : type === 'ROAD' || type === 'ACCIDENT'
      ? 'roadClear'
      : 'voteOver';
