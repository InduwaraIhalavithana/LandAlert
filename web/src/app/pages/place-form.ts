import { HttpClient, httpResource } from '@angular/common/http';
import {
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { type Division, nameOf } from '../api/divisions';
import { type Place, type Reach, type Spots, addPlace } from '../api/places';
import { NAME_LENGTH, type Problem } from '../api/problem';
import { I18n } from '../i18n/i18n';
import { AreaPick } from '../shared/area-pick';
import { Field, allRight } from '../shared/field';
import { Icon } from '../shared/icon';
import { locate } from '../shared/locate';
import { sending } from '../shared/sending';
import { STREETS, type Spot, StreetMap } from '../shared/street-map';
import { Trouble } from '../shared/trouble';
import { ReachPick } from './reach-pick';

type Way = 'map' | 'here' | 'list';

export const badName = (name: string): Problem | false =>
  (!name.trim() || [...name.trim()].length > NAME_LENGTH) && {
    text: 'badName',
    count: NAME_LENGTH,
  };

/** Adds a place in one of three ways: a pin on the street map, where the visitor is now, or an area from the list. */
@Component({
  selector: 'app-place-form',
  imports: [AreaPick, Field, Icon, ReachPick, StreetMap, Trouble],
  templateUrl: './place-form.html',
})
export class PlaceForm {
  readonly divisions = input.required<Division[]>();
  readonly closable = input(false);
  readonly added = output<Place>();
  readonly closed = output();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly send = sending();
  protected readonly name = signal('');
  protected readonly way = signal<Way | undefined>(undefined);
  protected readonly reach = signal<Reach>('3');
  /** The area pressed in the search, which the page also lights up on the island. */
  readonly area = model<string>();
  protected readonly pinned = signal<Spot | undefined>(undefined);
  protected readonly here = signal<Spot | undefined>(undefined);
  protected readonly looking = signal(false);
  protected readonly goTo = signal<{ spot: Spot; zoom: number } | undefined>(undefined);

  /** Only needed with an area, so only loaded then. */
  protected readonly spots = httpResource<Spots>(() =>
    this.way() === 'map' || this.way() === 'list' ? '/spots.json' : undefined,
  );

  protected readonly ways = computed(() => [
    { way: 'map' as const, icon: 'map', name: this.t().whereMap },
    { way: 'here' as const, icon: 'target', name: this.t().whereHere },
    { way: 'list' as const, icon: 'list', name: this.t().whereList },
  ]);
  protected readonly names = computed(() => [
    this.t().nameHome,
    this.t().nameWork,
    this.t().nameParents,
  ]);
  protected readonly areaName = computed(() => {
    const area = this.divisions().find((d) => d.code === this.area());
    return area && nameOf(area, this.i18n.language());
  });

  /** Save was pressed before the spot of the chosen area had arrived. */
  protected readonly waits = signal(false);

  private readonly http = inject(HttpClient);
  private readonly nameField = viewChild.required<Field>('nameField');

  constructor() {
    effect(() => {
      const spot = this.areaSpot();
      if (spot && this.way() === 'map') this.goTo.set({ spot, zoom: STREETS - 1 });
    });
    effect(() => {
      if (!this.waits() || this.spots.isLoading()) return;
      this.waits.set(false);
      untracked(() => this.save(false));
    });
  }

  protected choose(way: Way): void {
    this.way.set(way);
    this.waits.set(false);
    this.area.set(undefined);
    this.pinned.set(undefined);
    this.here.set(undefined);
    this.goTo.set(undefined);
    this.send.problem.set(undefined);
  }

  protected find(): void {
    if (this.looking()) return;
    const way = this.way();
    this.looking.set(true);
    this.send.problem.set(undefined);
    locate()
      .then((spot) => {
        if (this.way() !== way) return;
        if (way === 'map') this.goTo.set({ spot, zoom: STREETS + 2 });
        else this.here.set(spot);
      })
      .catch((problem: Problem) => {
        if (this.way() === way) this.send.problem.set(problem);
      })
      .finally(() => this.looking.set(false));
  }

  /** `ask`: when the spots of the areas did not arrive, ask for them again. */
  protected save(ask = true): void {
    if (!allRight([this.nameField(), badName(this.name())])) return;
    const way = this.way();
    if (way === 'list' && this.area() && ask && this.spots.error()) this.spots.reload();
    if (way === 'list' && this.area() && this.spots.isLoading()) {
      this.send.problem.set(undefined);
      this.waits.set(true);
      return;
    }
    const spot = { map: this.pinned(), here: this.here(), list: this.areaSpot() }[way ?? 'list'];
    if (!way || !spot) {
      const text = this.spots.error() ? 'statusDown' : way === 'map' ? 'mapCloser' : 'noWhere';
      this.send.problem.set({ text });
      return;
    }
    const [latitude, longitude] = spot;
    // An area has no exact spot, so a distance from its middle would mean nothing.
    const reach = way === 'list' ? 'AREA' : this.reach();
    this.send.run(
      addPlace(this.http, { name: this.name().trim(), latitude, longitude, reach }),
      (place) => this.added.emit(place),
    );
  }

  private areaSpot(): Spot | undefined {
    const area = this.area();
    return area && this.spots.hasValue() ? this.spots.value()[area] : undefined;
  }
}
