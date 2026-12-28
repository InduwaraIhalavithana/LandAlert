import { HttpClient } from '@angular/common/http';
import {
  Component,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { Account } from '../api/account';
import { type Device, deleteDevice, deviceResource, saveDevice } from '../api/device';
import type { Messages } from '../i18n/en';
import { I18n, LANGUAGES, type Language } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { address, forbidden, lack, subscribe, unsubscribe } from '../shared/push';
import { sending } from '../shared/sending';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';

/** Turns alerts on or off for this browser, and says in which language they come. */
@Component({
  selector: 'app-alerts-card',
  imports: [Icon, RouterLink, Trouble, Waiting],
  templateUrl: './alerts-card.html',
})
export class AlertsCard {
  private readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly send = sending();
  protected readonly lack = lack();
  protected readonly forbidden = signal(forbidden());
  /** What the browser itself says: undefined until it has answered, null when it has no address. */
  private readonly here = signal<string | null | undefined>(undefined);
  protected readonly device = deviceResource(() => this.account.who()?.email);
  private readonly saved = computed(() =>
    this.device.hasValue() ? this.device.value() : undefined,
  );
  protected readonly known = computed(() => !!this.saved() && this.here() !== undefined);
  /** Both must agree: the server can have an address that the browser has thrown away. */
  protected readonly on = computed(() => {
    const endpoint = this.saved()?.endpoint;
    return !!endpoint && endpoint === this.here() && !this.forbidden();
  });
  protected readonly language = linkedSignal<Language>(
    () => this.saved()?.language ?? this.i18n.language(),
  );
  protected readonly languages = LANGUAGES.map((code) => ({
    code,
    name: { en: 'English', si: 'සිංහල', ta: 'தமிழ்' }[code],
  }));
  protected readonly asking = signal(false);
  protected readonly busy = computed(() => this.asking() || this.send.busy());

  private readonly account = inject(Account);
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();
  private renewed = false;

  constructor() {
    this.look();
    // The browser got a new address since. It was on, so it stays on.
    effect(() => {
      const saved = this.saved();
      const here = this.here();
      if (!saved?.endpoint || !here || saved.endpoint === here || this.renewed) return;
      this.renewed = true;
      untracked(() => void this.turnOn(false));
    });
  }

  /** `pressed`: the button was, and it is gone afterwards. */
  protected async turnOn(pressed: boolean): Promise<void> {
    const device = this.saved();
    if (!device || this.busy()) return;
    this.asking.set(true);
    this.send.problem.set(undefined);
    const mine = await subscribe(device.key).catch(() => null);
    this.asking.set(false);
    this.forbidden.set(forbidden());
    if (!mine) {
      const why: keyof Messages = mine === null ? 'alertsNoAddress' : 'alertsNotAllowed';
      // When it is forbidden for good, the card itself says so.
      if (!this.forbidden()) this.send.problem.set({ text: why });
      else if (pressed) this.focus('alerts');
      return;
    }
    const language = this.language();
    const kept = (): void => {
      this.here.set(mine.endpoint);
      this.keep({ key: device.key, endpoint: mine.endpoint, language });
      if (pressed) this.focus('alerts');
    };
    // Not saved: the choice goes back to what the server has.
    const failed = (): void => {
      if (device.language) this.language.set(device.language);
    };
    this.send.run(saveDevice(this.http, { ...mine, language }), kept, failed);
  }

  protected turnOff(): void {
    const key = this.saved()?.key;
    if (!key || this.busy()) return;
    this.send.run(deleteDevice(this.http), () => {
      void unsubscribe();
      this.here.set(null);
      this.keep({ key });
      this.focus('alerts');
    });
  }

  /** While alerts are on it is saved at once. */
  protected choose(language: Language): void {
    if (this.busy()) return;
    this.language.set(language);
    if (this.on()) void this.turnOn(false);
  }

  private keep(device: Device): void {
    this.device.set(device);
  }

  private look(): void {
    address().then(
      (endpoint) => this.here.set(endpoint ?? null),
      () => this.here.set(null),
    );
  }
}
