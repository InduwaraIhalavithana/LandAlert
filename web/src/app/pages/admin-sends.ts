import { HttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { type FailedSend, failedSends } from '../api/admin';
import { Reports } from '../api/reports';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { KINDS } from '../shared/kinds';
import { sending } from '../shared/sending';
import { Times } from '../shared/times';
import { ListEnd } from './list-end';

const ABOUT: Record<FailedSend['kind'], keyof Messages> = {
  WARNING: 'sendWarning',
  CLEARED: 'sendCleared',
  HIDDEN: 'sendCorrection',
};

/** Alerts that did not arrive, and why. Never whose they were. */
@Component({
  selector: 'app-admin-sends',
  imports: [Icon, ListEnd],
  template: `
    <p class="under">{{ t().sendsText }}</p>
    <ul class="adm-cards">
      @for (s of sends(); track s.id) {
        <li class="card adm-card">
          <app-icon class="warning-type" [name]="kinds[s.type].icon" />
          <h3 tabindex="-1" [id]="'card-' + s.id">{{ t()[kinds[s.type].name] }} {{ s.report }}</h3>
          <dl>
            <div>
              <dt>{{ t().sendKind }}</dt>
              <dd>{{ t()[about[s.kind]] }}</dd>
            </div>
            <div>
              <dt>{{ t().sendGivenUp }}</dt>
              <dd>
                <time [attr.datetime]="s.doneAt">{{ times.short(s.doneAt, reports.now()) }}</time>
              </dd>
            </div>
            <div>
              <dt>{{ t().sendTries }}</dt>
              <dd>{{ i18n.count('{count}', s.tries) }}</dd>
            </div>
            <div>
              <dt>{{ t().sendAnswer }}</dt>
              <dd>{{ s.answer ?? t().sendSilent }}</dd>
            </div>
          </dl>
        </li>
      }
    </ul>
    <app-list-end
      [send]="send"
      [empty]="!sends().length"
      [more]="more()"
      [none]="t().sendsNone"
      (wanted)="load()"
    />
  `,
})
export class AdminSends {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly reports = inject(Reports).watch();
  protected readonly kinds = KINDS;
  protected readonly about = ABOUT;
  protected readonly send = sending();
  protected readonly sends = signal<FailedSend[]>([]);
  protected readonly more = signal(false);
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();

  constructor() {
    this.load();
  }

  /** The newest ones, or the ones after the last that is shown. */
  protected load(): void {
    const last = this.sends().at(-1)?.id;
    this.send.run(failedSends(this.http, last), (page) => {
      this.sends.update((shown) => [...shown, ...page.sends]);
      this.more.set(page.more);
      // The button is gone with the last page, so the keyboard goes on from the first new one.
      if (last && !page.more) this.focus(`card-${page.sends[0]?.id}`);
    });
  }
}
