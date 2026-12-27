import { Injectable, computed, inject } from '@angular/core';
import { I18n } from '../i18n/i18n';

const ZONE = { timeZone: 'Asia/Colombo' } as const;
/** Keeps "AM" on the line of its time. */
const whole = (text: string) => text.replace(/\s(?=[AP]M$)/, '\u00a0');
const DAY = new Intl.DateTimeFormat('sv', ZONE);

/** Dates and times in the chosen language, always in Sri Lanka time. */
@Injectable({ providedIn: 'root' })
export class Times {
  private readonly i18n = inject(I18n);
  private readonly formats = computed(() => {
    const language = this.i18n.language();
    // Chrome knows no Sinhala dates and would show English ones. Swedish writes 2026-12-24 14:45, without words.
    const [locale, dateStyle] =
      language === 'si' ? (['sv', 'short'] as const) : ([language, 'medium'] as const);
    return {
      full: new Intl.DateTimeFormat(locale, { ...ZONE, dateStyle, timeStyle: 'short' }),
      clock: new Intl.DateTimeFormat(locale, { ...ZONE, timeStyle: 'short' }),
    };
  });

  full(at: string): string {
    return whole(this.formats().full.format(new Date(at)));
  }

  /** Only the time today, with the date on any other day. */
  short(at: string, now: number): string {
    const date = new Date(at);
    return DAY.format(date) === DAY.format(now)
      ? whole(this.formats().clock.format(date))
      : this.full(at);
  }

  ago(at: string, now: number): string {
    const minutes = Math.max(0, Math.floor((now - Date.parse(at)) / 60_000));
    const t = this.i18n.t();
    if (!minutes) return t.agoNow;
    return minutes < 60
      ? this.i18n.count(t.agoMinutes, minutes)
      : this.i18n.count(t.agoHours, Math.floor(minutes / 60));
  }
}
