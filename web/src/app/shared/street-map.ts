import {
  Component,
  DestroyRef,
  type ElementRef,
  afterNextRender,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import type { Map as LeafletMap, TileLayer } from 'leaflet';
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
        tabindex="-1"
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
        <p class="problem">
          <app-icon name="alert" />{{ marker() ? t().mapSpotDown : t().mapDownPost }}
        </p>
      }
    </div>
    @if (broken()) {
      <button type="button" class="link" (click)="again()">{{ t().retry }}</button>
    }
  `,
})
export class StreetMap {
  /** Where it opens, otherwise on the whole island. Only read when the map is made, so it can follow the pin. */
  readonly start = input<{ spot: Spot; zoom: number }>();
  /** Set once, when the map is made. */
  readonly marker = input<Spot>();
  /** The spot under the pin, or nothing while the map is too far out to be exact. Silent until a picture was seen: nobody can choose a spot on an empty map. */
  readonly spot = output<Spot | undefined>();

  protected readonly t = inject(I18n).t;
  protected readonly broken = signal(false);
  protected readonly zoom = signal(0);

  private readonly box = viewChild.required<ElementRef<HTMLElement>>('box');
  private map: LeafletMap | undefined;
  private tiles: TileLayer | undefined;
  private seen = false;
  private gone = false;

  constructor() {
    afterNextRender(() => this.make());
    inject(DestroyRef).onDestroy(() => {
      this.gone = true;
      this.map?.remove();
    });
  }

  protected closer(steps: number): void {
    this.map?.setZoom(this.zoom() + steps);
  }

  /** The pictures or the map itself did not come. The button goes away, so the keyboard goes on from the map. */
  protected again(): void {
    this.box().nativeElement.focus({ preventScroll: true });
    this.broken.set(false);
    if (this.tiles) this.tiles.redraw();
    else this.make();
  }

  private make(): void {
    this.open().catch((error: unknown) => {
      console.error('The street map did not open', error);
      this.broken.set(true);
    });
  }

  private tell(): void {
    const map = this.map;
    // Leaflet says that it moved 0.2 s after a change of size, even when the map was removed meanwhile.
    if (!map || this.gone || !this.seen) return;
    const { lat, lng } = map.getCenter();
    this.spot.emit(map.getZoom() >= STREETS ? [lat, lng] : undefined);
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
    this.map = map;
    this.tiles = leaflet
      .tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        // The rest of the site sends no address of its own. OpenStreetMap asks for one: it gets the site's name, never the page.
        referrerPolicy: 'strict-origin-when-cross-origin',
      })
      .on('tileerror', () => this.broken.set(true))
      .on('tileload', () => {
        this.broken.set(false);
        if (this.seen) return;
        this.seen = true;
        this.tell();
      });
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
      this.tiles.addTo(map);
      return;
    }
    // A tap on the whole island cannot be exact, so it also goes closer.
    map.on('click', (e) => {
      const zoom = map.getZoom();
      map.setView(e.latlng, zoom < STREETS + 2 ? Math.max(zoom + 2, 10) : zoom);
    });
    map.on('moveend zoomend', () => {
      if (this.gone) return;
      this.zoom.set(map.getZoom());
      this.tell();
    });
    const start = this.start();
    if (start) map.setView(start.spot, start.zoom);
    else map.fitBounds(ISLAND);
    // Last, so that only the pictures of this view are asked for.
    this.tiles.addTo(map);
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
