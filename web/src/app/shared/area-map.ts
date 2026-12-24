import { httpResource } from '@angular/common/http';
import { Component, computed, input, output } from '@angular/core';

/** The map of all areas, from public/map.json. Decoration for a mouse or finger: every page using it also has the names as text. */
@Component({
  selector: 'app-area-map',
  template: `
    @if (map.hasValue()) {
      <svg class="map" viewBox="-2 -2 404 675" aria-hidden="true">
        <!-- The mask keeps the outline on the sea side: the areas can be clear, so nothing may show through them. -->
        <mask id="sea" maskUnits="userSpaceOnUse" x="-20" y="-20" width="440" height="711">
          <rect x="-20" y="-20" width="440" height="711" fill="#fff" />
          <path [attr.d]="island()" fill="#000" stroke="#000" stroke-width="1" />
        </mask>
        <path class="coast" mask="url(#sea)" [attr.d]="island()" />
        @for (area of areas(); track area.code) {
          <path
            class="area"
            [class.lit]="lit().has(area.code)"
            [class.picked]="picked() === area.code"
            [attr.data-code]="area.code"
            [attr.d]="area.path"
          />
        }
        @for (area of centre(); track area.code) {
          <circle class="ring r1" r="80" [attr.cx]="area.x" [attr.cy]="area.y" />
          <circle class="ring r2" r="80" [attr.cx]="area.x" [attr.cy]="area.y" />
          <circle class="ring r3" r="80" [attr.cx]="area.x" [attr.cy]="area.y" />
        }
      </svg>
    }
  `,
  host: {
    '(click)': 'send($event, pick)',
    '(pointerover)': 'send($event, point)',
    '(pointerleave)': 'point.emit(undefined)',
  },
})
export class AreaMap {
  /** Codes of the areas to light up. */
  readonly lit = input<ReadonlySet<string>>(new Set());
  readonly picked = input<string>();
  readonly pick = output<string | undefined>();
  readonly point = output<string | undefined>();

  protected readonly map = httpResource<Record<string, [number, number, string]>>(
    () => '/map.json',
  );
  protected readonly areas = computed(() =>
    Object.entries(this.map.hasValue() ? this.map.value() : {}).map(([code, [x, y, path]]) => ({
      code,
      x,
      y,
      path,
    })),
  );
  protected readonly island = computed(() =>
    this.areas()
      .map((a) => a.path)
      .join(''),
  );
  protected readonly centre = computed(() => this.areas().filter((a) => a.code === this.picked()));

  protected send(event: Event, to: { emit(code: string | undefined): void }): void {
    const code = (event.target as Element).getAttribute('data-code') ?? undefined;
    if (code || event.type !== 'click') to.emit(code);
  }
}
