import {
  Component,
  DestroyRef,
  type ElementRef,
  afterNextRender,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import type { Map as LeafletMap } from 'leaflet';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { ICONS, Icon } from './icon';

export type Spot = [latitude: number, longitude: number];

/** Streets can be told apart from here on. A pin set further out could land in the wrong area. */
export const STREETS = 14;
const ISLAND: [Spot, Spot] = [
  [5.7, 79.3],
  [10, 82.1],
];

/**
 * The street map with a pin that stays in the middle: the map moves under it. So a finger, a mouse and the arrow keys all work the same way.
 * With a `marker` it only shows that spot: the pin then moves with the map.
 * Only made when the visitor asks for it, because OpenStreetMap then sees their internet address.
 */
@Component({
  selector: 'app-street-map',
  imports: [Icon],
  template: `
    <div class="street">
      <div
        class="street-map"
        role="application"
        [attr.aria-label]="marker() ? t().mapSpotLabel : t().mapLabel"
        [attr.data-zoom]="zoom()"
        #box
      ></div>
      @if (!marker()) {
        <app-icon class="street-pin" name="pin" />
      }
      <div class="street-buttons">
        <button type="button" class="round" [attr.aria-label]="t().mapIn" (click)="closer(1)">
          <app-icon name="plus" />
        </button>
        <button type="button" class="round" [attr.aria-label]="t().mapOut" (click)="closer(-1)">
          <app-icon name="minus" />
        </button>
      </div>
      <a class="street-credit" href="https://www.openstreetmap.org/copyright" target="_blank"
        >© OpenStreetMap contributors</a
      >
    </div>
    <div role="alert">
      @if (broken()) {
        <p class="problem"><app-icon name="alert" />{{ t()[marker() ? 'mapSpotDown' : down()] }}</p>
      }
    </div>
  `,
})
export class StreetMap {
  /** Goes there and zooms in when it changes. */
  readonly goTo = input<{ spot: Spot; zoom: number }>();
  /** Set once, when the map is made. */
  readonly marker = input<Spot>();
  /** What to do instead when the pictures do not load. */
  readonly down = input<keyof Messages>('mapDown');
  /** The spot under the pin, or nothing while the map is too far out to be exact. */
  readonly spot = output<Spot | undefined>();

  protected readonly t = inject(I18n).t;
  protected readonly broken = signal(false);
  protected readonly zoom = signal(0);

  private readonly box = viewChild.required<ElementRef<HTMLElement>>('box');
  private readonly map = signal<LeafletMap | undefined>(undefined);
  private gone = false;

  constructor() {
    afterNextRender(() => {
      this.open().catch((error: unknown) => {
        console.error('The street map did not open', error);
        this.broken.set(true);
      });
    });
    effect(() => {
      const map = this.map();
      const to = this.goTo();
      if (map && to) untracked(() => map.setView(to.spot, to.zoom, { animate: false }));
    });
    inject(DestroyRef).onDestroy(() => {
      this.gone = true;
      this.map()?.remove();
    });
  }

  protected closer(steps: number): void {
    this.map()?.setZoom(this.zoom() + steps);
  }

  private async open(): Promise<void> {
    const [leaflet] = await Promise.all([import('leaflet/dist/leaflet-src.esm.js'), style()]);
    if (this.gone) return;
    const box = this.box().nativeElement;
    const map = leaflet.map(box, {
      zoomControl: false,
      // Our own link instead, without Leaflet's flag.
      attributionControl: false,
      // The pin is in the middle, so zooming must keep the middle.
      scrollWheelZoom: 'center',
      touchZoom: 'center',
      doubleClickZoom: false,
      // Without this the map glides on after a quick drag, away from the place.
      inertia: false,
      maxBounds: leaflet.latLngBounds(ISLAND).pad(0.5),
      minZoom: 6,
    });
    leaflet
      .tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        // The rest of the site sends no address of its own. OpenStreetMap asks for one: it gets the site's name, never the page.
        referrerPolicy: 'strict-origin-when-cross-origin',
      })
      .on('tileerror', () => this.broken.set(true))
      .on('tileload', () => this.broken.set(false))
      .addTo(map);
    const marker = this.marker();
    if (marker) {
      leaflet
        .marker(marker, {
          interactive: false,
          keyboard: false,
          icon: leaflet.divIcon({
            className: 'street-marker',
            html: `<svg class="icon" aria-hidden="true"><use href="${ICONS}#pin"/></svg>`,
            iconSize: [56, 56],
            iconAnchor: [28, 49],
          }),
        })
        .addTo(map);
      map.on('zoomend', () => this.zoom.set(map.getZoom()));
      map.setView(marker, STREETS + 1);
      this.zoom.set(map.getZoom());
      this.map.set(map);
      return;
    }
    // A tap on the whole island cannot be exact, so it also goes closer.
    map.on('click', (e) => {
      const zoom = map.getZoom();
      map.setView(e.latlng, zoom < STREETS + 2 ? Math.max(zoom + 2, 10) : zoom);
    });
    map.on('moveend zoomend', () => {
      // Leaflet says this 0.2 s after a change of size, even when the map was removed meanwhile.
      if (this.gone) return;
      const zoom = map.getZoom();
      const { lat, lng } = map.getCenter();
      this.zoom.set(zoom);
      this.spot.emit(zoom >= STREETS ? [lat, lng] : undefined);
    });
    map.fitBounds(ISLAND);
    this.map.set(map);
  }
}

/** Leaflet's own styles, made by the build from its package. Loaded with the first map only. */
function style(): Promise<void> {
  if (document.querySelector('link[href="/street-map.css"]')) return Promise.resolve();
  return new Promise((done, failed) => {
    const link = document.createElement('link');
    link.rel = 'stylesheet';
    link.href = '/street-map.css';
    link.onload = () => done();
    link.onerror = () => {
      link.remove();
      failed(new Error('street-map.css did not load'));
    };
    document.head.append(link);
  });
}
