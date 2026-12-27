import { HttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { type Blocked, blockedPeople, unblock } from '../api/admin';
import { isLost } from '../api/problem';
import { Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { Times } from '../shared/times';
import { Trouble } from '../shared/trouble';
import { ListEnd } from './list-end';

/** People with too many strikes. The admin sees them as a number only. */
@Component({
  selector: 'app-admin-blocked',
  imports: [Icon, ListEnd, Trouble],
  template: `
    <p class="under">{{ t().blockedText }}</p>
    <div class="adm-note" id="note" tabindex="-1">
      <div role="status">
        @if (done()) {
          <p class="card said"><app-icon name="check" />{{ t().unblocked }}</p>
        }
      </div>
      @if (!open() && act.problem()) {
        <app-trouble class="card" [text]="act.problemText()" />
      }
    </div>
    <ul class="adm-cards">
      @for (person of people(); track person.account) {
        <li class="card adm-card">
          <app-icon class="warning-type" name="lock" />
          <h3 tabindex="-1" [id]="'card-' + person.account">
            {{ t().account }} {{ person.account }}
          </h3>
          <dl>
            <div>
              <dt>{{ t().strikes }}</dt>
              <dd>{{ i18n.count('{count}', person.strikes) }}</dd>
            </div>
            <div>
              <dt>{{ t().lastStrike }}</dt>
              <dd>
                <time [attr.datetime]="person.since">{{
                  times.short(person.since, reports.now())
                }}</time>
              </dd>
            </div>
          </dl>
          @if (open() === person.account) {
            <div class="sure">
              <p id="sure" tabindex="-1">
                <strong>{{ t().unblockSure }}</strong> {{ t().unblockText }}
              </p>
              <app-trouble [text]="act.problemText()" />
              <div class="buttons">
                <button
                  type="button"
                  class="button"
                  [attr.aria-disabled]="act.busy()"
                  (click)="free(person)"
                >
                  {{ act.busy() ? t().wait : t().unblock }}
                </button>
                <button type="button" class="button second" (click)="show(undefined)">
                  {{ t().cancel }}
                </button>
              </div>
            </div>
          } @else {
            <div class="buttons">
              <button
                type="button"
                class="button second"
                [id]="'ask-' + person.account"
                [attr.aria-label]="t().unblock + ': ' + t().account + ' ' + person.account"
                (click)="show(person.account)"
              >
                {{ t().unblock }}
              </button>
            </div>
          }
        </li>
      }
    </ul>
    <app-list-end
      [send]="send"
      [empty]="!people().length"
      [none]="t().blockedNone"
      (wanted)="load()"
    />
  `,
})
export class AdminBlocked {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly reports = inject(Reports).watch();
  protected readonly send = sending();
  protected readonly act = sending();
  protected readonly people = signal<Blocked[]>([]);
  /** The account whose question is open. */
  protected readonly open = signal<number | undefined>(undefined);
  protected readonly done = signal(false);
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();

  constructor() {
    this.load();
  }

  protected load(): void {
    this.send.run(blockedPeople(this.http), (people) => this.people.set(people));
  }

  protected show(account: number | undefined): void {
    if (this.act.busy()) return;
    const before = this.open();
    this.act.problem.set(undefined);
    this.done.set(false);
    this.open.set(account);
    this.focus(account ? 'sure' : `ask-${before}`);
  }

  protected free({ account }: Blocked): void {
    this.act.run(
      unblock(this.http, account),
      () => {
        this.done.set(true);
        this.remove(account);
      },
      // Refused: this person is not blocked any more.
      (error) => {
        if (!isLost(error)) this.remove(account);
      },
    );
  }

  private remove(account: number): void {
    const at = this.people().findIndex((p) => p.account === account);
    this.people.update((all) => all.filter((p) => p.account !== account));
    this.open.set(undefined);
    const next = this.people()[at] ?? this.people().at(-1);
    this.focus(`card-${next?.account}`, 'none', 'note');
  }
}
