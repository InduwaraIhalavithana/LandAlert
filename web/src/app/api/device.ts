import { type HttpClient, httpResource } from '@angular/common/http';
import { timeout } from 'rxjs';
import type { Language } from '../i18n/i18n';
import type { components } from './schema';

type Schemas = components['schemas'];
/** `endpoint` and `language` are there only while this browser gets alerts for the person who is signed in. */
export type Device = { key: string; endpoint?: string | null; language?: Language | null };
export type NewDevice = Schemas['NewDevice'];

const URL = '/api/v1/me/device';
const PATIENCE = 20_000;

/** Asked again for another person: a browser gets the alerts of one at a time. */
export const deviceResource = (who: () => string | undefined) =>
  httpResource<Device>(() => (who() ? { url: URL } : undefined));

/** Also for another language. */
export const saveDevice = (http: HttpClient, device: NewDevice) =>
  http.put(URL, device).pipe(timeout(PATIENCE));

export const deleteDevice = (http: HttpClient) => http.delete(URL).pipe(timeout(PATIENCE));
