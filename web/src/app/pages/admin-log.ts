import { HttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { ACTIONS, type LogEntry, logPage } from '../api/admin';
import { I18n } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { Times } from '../shared/times';
import { ListEnd } from './list-end';

/** Everything the admin did. */
@Component({
  selector: 'app-admin-log',
  imports: [Icon, ListEnd],
  template: `
    <p class="under">{{ t().adminLogText }}</p>
    <ol class="adm-log">
      @for (entry of entries(); track entry.id) {
        <li class="card" tabindex="-1" [id]="'line-' + entry.id">
          <app-icon [name]="actions[entry.action].icon" />
          <strong>{{ t()[actions[entry.action].text] }} {{ entry.about }}</strong>
          <span>{{ entry.who }}</span>
          <time [attr.datetime]="entry.doneAt">{{ times.full(entry.doneAt) }}</time>
        </li>
      }
    </ol>
    <app-list-end [send]="send" [empty]="!entries().length" [more]="more()" (wanted)="load()" />
  `,
})
export class AdminLog {
  protected readonly t = inject(I18n).t;
  protected readonly times = inject(Times);
  protected readonly actions = ACTIONS;
  protected readonly send = sending();
  protected readonly entries = signal<LogEntry[]>([]);
  protected readonly more = signal(false);
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();

  constructor() {
    this.load();
  }

  /** The newest lines, or the ones after the last line shown. */
  protected load(): void {
    const last = this.entries().at(-1)?.id;
    this.send.run(logPage(this.http, last), (page) => {
      this.entries.update((shown) => [...shown, ...page.entries]);
      this.more.set(page.more);
      // The button is gone with the last page, so the keyboard goes on from the first new line.
      if (last && !page.more) this.focus(`line-${page.entries[0]?.id}`);
    });
  }
}
