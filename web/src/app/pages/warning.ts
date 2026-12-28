import '../shared/together';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { Account } from '../api/account';
import { divisionsResource, nameOf } from '../api/divisions';
import { type Report, Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { AreaMap } from '../shared/area-map';
import { Calls } from '../shared/calls';
import { Icon } from '../shared/icon';
import { KINDS, stateOf } from '../shared/kinds';
import { OldNote } from '../shared/old-note';
import { Said } from '../shared/said';
import { type Spot, StreetMap } from '../shared/street-map';
import { Times } from '../shared/times';
import { Waiting } from '../shared/waiting';
import { WarningPush } from './warning-push';
import { WarningVote } from './warning-vote';

/** One warning, from the same list as the other pages, so it changes and ends here at the same moment. */
@Component({
  selector: 'app-warning',
  host: { class: 'wrap' },
  imports: [
    AreaMap,
    Calls,
    Icon,
    OldNote,
    RouterLink,
    Said,
    StreetMap,
    Waiting,
    WarningPush,
    WarningVote,
  ],
  templateUrl: './warning.html',
})
export class Warning {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly account = inject(Account);
  protected readonly reports = inject(Reports).watch();
  protected readonly divisions = divisionsResource();
  /** Only when pressed, because OpenStreetMap then sees the visitor's internet address. */
  protected readonly streets = signal(false);

  private readonly id = toSignal(
    inject(ActivatedRoute).paramMap.pipe(map((p) => Number(p.get('id')))),
  );
  protected readonly report = computed(() => this.reports.all()?.find((r) => r.id === this.id()));
  /** The same object while the spot is the same: a new one would move the map back at every reading. */
  protected readonly spot = computed<Spot>(
    () => {
      const r = this.report();
      return [r?.latitude ?? 0, r?.longitude ?? 0];
    },
    { equal: (a, b) => a[0] === b[0] && a[1] === b[1] },
  );

  protected readonly lit = computed(() => new Set(this.report()?.areas));
  protected readonly state = stateOf;

  protected kind(r: Report) {
    return KINDS[r.type];
  }

  protected area(r: Report): string {
    const all = this.divisions.hasValue() ? this.divisions.value() : [];
    const language = this.i18n.language();
    return all
      .filter((d) => r.areas.includes(d.code))
      .map((d) => nameOf(d, language))
      .join(', ');
  }
}
