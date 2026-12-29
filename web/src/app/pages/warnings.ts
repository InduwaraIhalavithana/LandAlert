import '../shared/together';
import { Component, type ElementRef, computed, inject, viewChild } from '@angular/core';
import { divisionsResource, nameOf } from '../api/divisions';
import { Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { RouterLink } from '@angular/router';
import { AreaPick } from '../shared/area-pick';
import { Icon } from '../shared/icon';
import { MyArea, STEP } from '../shared/my-area';
import { OldNote } from '../shared/old-note';
import { Said } from '../shared/said';
import { Waiting } from '../shared/waiting';
import { WarningList } from '../shared/warning-list';
import { WarningMap } from '../shared/warning-map';

/** The warnings of the whole country or of one area, on a map and as a list. */
@Component({
  selector: 'app-warnings',
  host: { class: 'wrap' },
  imports: [AreaPick, Icon, OldNote, RouterLink, Said, Waiting, WarningList, WarningMap],
  templateUrl: './warnings.html',
})
export class Warnings {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly divisions = divisionsResource();
  protected readonly reports = inject(Reports).watch();
  protected readonly area = inject(MyArea);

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
    this.heading().nativeElement.focus({ preventScroll: true });
  }
}
