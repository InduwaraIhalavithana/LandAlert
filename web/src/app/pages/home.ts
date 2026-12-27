import '../shared/together';
import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { divisionsResource, nameOf, search } from '../api/divisions';
import { I18n, LANGUAGES } from '../i18n/i18n';
import { AreaMap } from '../shared/area-map';
import { Icon } from '../shared/icon';
import { Logo } from '../shared/logo';
import { MyArea } from '../shared/my-area';
import { PHOTOS } from '../shared/photo-list';
import { Photos } from '../shared/photos';

/** Shown before anything is typed. */
const EXAMPLES = ['Colombo', 'Ratnapura', 'Jaffna', 'Badulla', 'Matale'];
const MOST = 6;

@Component({
  selector: 'app-home',
  imports: [RouterLink, AreaMap, Icon, Logo, Photos],
  templateUrl: './home.html',
})
export class Home {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly divisions = divisionsResource();
  protected readonly area = inject(MyArea);
  protected readonly text = signal('');
  protected readonly picked = signal<string | undefined>(undefined);
  protected readonly pointed = signal<string | undefined>(undefined);

  private readonly all = computed(() => (this.divisions.hasValue() ? this.divisions.value() : []));
  private readonly found = computed(() =>
    this.text().trim() ? search(this.all(), this.text()) : [],
  );
  protected readonly lit = computed(() => new Set(this.found().map((d) => d.code)));
  protected readonly choices = computed(() => {
    const language = this.i18n.language();
    const list = this.text().trim()
      ? this.found()
      : this.all().filter((d) => EXAMPLES.includes(d.nameEn));
    return list.slice(0, MOST).map((d) => ({ code: d.code, name: nameOf(d, language) }));
  });
  /** The chosen area in all three languages, the reader's own first. */
  protected readonly names = computed(() => {
    const area = this.all().find((d) => d.code === this.picked());
    const own = this.i18n.language();
    return (
      area &&
      [own, ...LANGUAGES.filter((l) => l !== own)].map((language) => ({
        language,
        name: nameOf(area, language),
      }))
    );
  });
  /** The name beside the map: the area under the mouse, or else the chosen one. */
  protected readonly label = computed(() => {
    const code = this.pointed() ?? this.picked();
    const division = this.all().find((d) => d.code === code);
    return division ? nameOf(division, this.i18n.language()) : '';
  });

  /** The map is below the search, so choosing a name brings it into view. */
  protected choose(code: string, map: HTMLElement): void {
    this.picked.set(code);
    map.scrollIntoView();
  }

  /** The router would jump back to the top, so the page scrolls itself. */
  protected go(event: Event, part: HTMLElement): void {
    event.preventDefault();
    part.scrollIntoView();
  }

  protected readonly types = computed(() => [
    { icon: 'wave', name: this.t().typeFlood },
    { icon: 'slope', name: this.t().typeLandslide },
    { icon: 'road', name: this.t().typeRoad },
    { icon: 'car', name: this.t().typeAccident },
    { icon: 'tree', name: this.t().typeTree },
    { icon: 'building', name: this.t().typeBuilding },
    { icon: 'power', name: this.t().typePower },
  ]);

  /** The planned rules: three other people confirm, then an alert goes out to places within 3 km. */
  protected readonly steps = computed(() => [
    { big: '1', unit: this.t().how1Unit, name: this.t().how1, text: this.t().how1Text },
    { big: '3', unit: this.t().how2Unit, name: this.t().how2, text: this.t().how2Text },
    {
      big: this.i18n.count(this.t().km, 3),
      unit: this.t().how3Unit,
      name: this.t().how3,
      text: this.t().how3Text,
    },
  ]);

  protected readonly photos = PHOTOS;
}
