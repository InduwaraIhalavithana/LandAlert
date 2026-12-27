import '../shared/together';
import { HttpClient } from '@angular/common/http';
import { Component, type ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { areasAt, divisionsResource, nameOf } from '../api/divisions';
import type { Problem } from '../api/problem';
import { Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { RouterLink } from '@angular/router';
import { AreaPick } from '../shared/area-pick';
import { Icon } from '../shared/icon';
import { locate } from '../shared/locate';
import { MyArea, STEP } from '../shared/my-area';
import { OldNote } from '../shared/old-note';
import { Said } from '../shared/said';
import { sending } from '../shared/sending';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';
import { WarningList } from '../shared/warning-list';
import { WarningMap } from '../shared/warning-map';

/** Without an account there is nothing to choose from but the search, so these say that. */
const INSTEAD: Partial<Record<Problem['text'], Problem['text']>> = {
  hereNo: 'hereNoSearch',
  hereRough: 'hereRoughSearch',
  outside: 'outsideSearch',
};

/** The warnings of the whole country or of one area, on a map and as a list. */
@Component({
  selector: 'app-warnings',
  host: { class: 'wrap' },
  imports: [AreaPick, Icon, OldNote, RouterLink, Said, Trouble, Waiting, WarningList, WarningMap],
  templateUrl: './warnings.html',
})
export class Warnings {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly divisions = divisionsResource();
  protected readonly reports = inject(Reports).watch();
  protected readonly area = inject(MyArea);
  protected readonly send = sending();
  protected readonly looking = signal(false);

  private readonly http = inject(HttpClient);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly search = viewChild(AreaPick);

  /** Asking a failed resource for its value throws. Without the names the warnings must still show. */
  protected readonly areaList = computed(() =>
    this.divisions.hasValue() ? this.divisions.value() : [],
  );
  protected readonly name = computed(() => {
    const language = this.i18n.language();
    return this.areaList()
      .filter((d) => this.area.codes().includes(d.code))
      .map((d) => nameOf(d, language))
      .join(', ');
  });
  /** In the server's order: confirmed ones first, then the newest. */
  protected readonly here = computed(() => {
    const codes = this.area.codes();
    const all = this.reports.all() ?? [];
    return codes.length ? all.filter((r) => r.areas.some((a) => codes.includes(a))) : all;
  });
  protected readonly shown = computed(() => this.here().slice(0, this.area.most()));

  protected more(): void {
    this.area.most.update((n) => n + STEP);
  }

  protected choose(codes: readonly string[]): void {
    this.area.choose(codes);
    this.search()?.clear();
    this.send.problem.set(undefined);
    this.heading().nativeElement.focus({ preventScroll: true });
  }

  protected find(): void {
    if (this.looking() || this.send.busy()) return;
    this.looking.set(true);
    this.send.problem.set(undefined);
    locate()
      .then(([latitude, longitude]) =>
        this.send.run(
          areasAt(this.http, latitude, longitude),
          (codes) => this.choose(codes),
          () => this.searchInstead(this.send.problem()),
        ),
      )
      .catch((problem: Problem) => this.searchInstead(problem))
      .finally(() => this.looking.set(false));
  }

  private searchInstead(problem: Problem | undefined): void {
    if (!problem) return;
    this.send.problem.set({ ...problem, text: INSTEAD[problem.text] ?? problem.text });
    this.search()?.focus();
  }
}
