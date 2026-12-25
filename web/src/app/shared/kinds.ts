import type { Report } from '../api/reports';
import type { Messages } from '../i18n/en';

type Key = keyof Messages;

/** Each type of warning: its icon, its name, what to do, and who to call. In the order of the home page. */
export const KINDS: Record<
  Report['type'],
  { icon: string; name: Key; advice: Key; calls: readonly ('117' | '119' | '1990' | '110')[] }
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
export function stateOf(report: Pick<Report, 'state' | 'type'>): {
  icon: string;
  name: Key;
  text: Key;
} {
  switch (report.state) {
    case 'NEW':
      return { icon: 'person', name: 'stateNew', text: 'stateNewText' };
    case 'CONFIRMED':
      return { icon: 'people', name: 'stateConfirmed', text: 'stateConfirmedText' };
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
