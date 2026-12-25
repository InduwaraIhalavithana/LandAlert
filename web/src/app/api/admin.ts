import type { HttpClient } from '@angular/common/http';
import type { Messages } from '../i18n/en';
import type { components } from './schema';

type Schemas = components['schemas'];
/** Some actions are about nothing in particular. */
export type LogEntry = Required<Omit<Schemas['LogEntry'], 'about'>> & { about?: number | null };
export type LogPage = { entries: LogEntry[]; more: boolean };

/** An action without a text here stops the build. */
export const ACTIONS: Record<LogEntry['action'], { text: keyof Messages; icon: string }> = {
  ACCOUNT_MADE: { text: 'logAccountMade', icon: 'people' },
  PASSWORD_SET: { text: 'logPasswordSet', icon: 'lock' },
  SIGNED_IN: { text: 'logSignedIn', icon: 'enter' },
  SIGNED_OUT: { text: 'logSignedOut', icon: 'leave' },
  HIDDEN_FAKE: { text: 'logHiddenFake', icon: 'eye-off' },
  HIDDEN_MISTAKE: { text: 'logHiddenMistake', icon: 'eye-off' },
  UNBLOCKED: { text: 'logUnblocked', icon: 'people' },
};

export function logPage(http: HttpClient, before?: number) {
  return http.get<LogPage>('/api/v1/admin/log', { params: before ? { before } : {} });
}
