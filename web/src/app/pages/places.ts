import '../shared/together';
import { HttpClient, httpResource } from '@angular/common/http';
import {
  Component,
  type ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { Account } from '../api/account';
import { divisionsResource, nameOf } from '../api/divisions';
import {
  MOST_PLACES,
  type Place,
  type Reach,
  type Spots,
  changePlace,
  deletePlace,
  isMiddle,
  placesResource,
} from '../api/places';
import { reasonOf } from '../api/problem';
import { Reports } from '../api/reports';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { AreaMap } from '../shared/area-map';
import { Field, allRight } from '../shared/field';
import { Icon } from '../shared/icon';
import { KINDS } from '../shared/kinds';
import { OldNote } from '../shared/old-note';
import { sending } from '../shared/sending';
import { SignInForm } from '../shared/sign-in-form';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';
import { AlertsCard } from './alerts-card';
import { PlaceForm, badName } from './place-form';
import { PlaceWarnings } from './place-warnings';
import { ReachPick } from './reach-pick';
import { TypesPick } from './types-pick';

/** Which place is open, and for what. One at a time. */
interface Open {
  id: number;
  what: 'change' | 'delete';
}

@Component({
  selector: 'app-places',
  host: { class: 'wrap' },
  imports: [
    AlertsCard,
    AreaMap,
    Field,
    Icon,
    OldNote,
    PlaceForm,
    PlaceWarnings,
    ReachPick,
    RouterLink,
    SignInForm,
    Trouble,
    TypesPick,
    Waiting,
  ],
  templateUrl: './places.html',
})
export class Places {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly account = inject(Account);
  protected readonly divisions = divisionsResource();
  protected readonly places = placesResource(() => this.account.who()?.email);
  protected readonly reports = inject(Reports).watch();
  protected readonly send = sending();

  protected readonly adding = signal(false);
  protected readonly open = signal<Open | undefined>(undefined);
  protected readonly chosen = signal<string | undefined>(undefined);
  protected readonly name = signal('');
  protected readonly reach = signal<Reach>('3');
  /** The types that send no alert for the place that is open. */
  protected readonly off = signal<readonly string[]>([]);
  protected readonly said = signal<keyof Messages | undefined>(undefined);

  protected readonly list = computed(() => (this.places.hasValue() ? this.places.value() : []));
  protected readonly areaList = computed(() =>
    this.divisions.hasValue() ? this.divisions.value() : [],
  );
  protected readonly left = computed(() => MOST_PLACES - this.list().length);
  protected readonly lit = computed(
    () => new Set([...this.list().flatMap((p) => p.areas), this.chosen() ?? '']),
  );

  private readonly spots = httpResource<Spots>(() =>
    this.open()?.what === 'change' ? '/spots.json' : undefined,
  );
  private readonly http = inject(HttpClient);
  private readonly injector = inject(Injector);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly nameField = viewChild<Field>('nameField');

  protected areas(place: Place): string {
    return this.areaList()
      .filter((d) => place.areas.includes(d.code))
      .map((d) => nameOf(d, this.i18n.language()))
      .join(', ');
  }

  protected reachText(place: Place): string {
    return place.reach === 'AREA'
      ? this.t().reachArea
      : this.i18n.count(this.t().reachNear, Number(place.reach));
  }

  protected offText(place: Place): string {
    return place.off.map((type) => this.t()[KINDS[type].name]).join(', ');
  }

  protected maybeMiddle(place: Place): boolean {
    return this.reach() !== 'AREA' && this.spots.hasValue() && isMiddle(place, this.spots.value());
  }

  protected add(open: boolean): void {
    this.close();
    this.chosen.set(undefined);
    this.adding.set(open);
    if (!open) this.toTop();
  }

  protected added(place: Place): void {
    this.places.update((all) => [...(all ?? []), place]);
    this.adding.set(false);
    this.chosen.set(undefined);
    this.finished('placeSaved');
  }

  protected show(place: Place, what: Open['what']): void {
    this.adding.set(false);
    this.chosen.set(undefined);
    this.close();
    this.name.set(place.name);
    this.reach.set(place.reach);
    this.off.set(place.off);
    this.open.set({ id: place.id, what });
    afterNextRender(
      () => {
        if (what === 'change') this.nameField()?.focus();
        else document.getElementById('sure')?.focus();
      },
      { injector: this.injector },
    );
  }

  protected close(): void {
    this.open.set(undefined);
    this.said.set(undefined);
    this.send.problem.set(undefined);
  }

  protected change(place: Place): void {
    const field = this.nameField();
    if (!field || !allRight([field, badName(this.name())])) return;
    this.send.run(
      changePlace(this.http, place.id, this.name().trim(), this.reach(), this.off()),
      (changed) => {
        this.places.update((all) => all?.map((p) => (p.id === changed.id ? changed : p)));
        this.finished('placeSaved');
      },
      (error) => this.maybeGone(error),
    );
  }

  protected remove(place: Place): void {
    this.send.run(
      deletePlace(this.http, place.id),
      () => {
        this.places.update((all) => all?.filter((p) => p.id !== place.id));
        this.finished('placeGone');
      },
      (error) => this.maybeGone(error),
    );
  }

  /** Deleted meanwhile in another window: show the list as it is now. */
  private maybeGone(error: unknown): void {
    if (reasonOf(error) === 'NO_PLACE') this.places.reload();
  }

  private finished(text: keyof Messages): void {
    this.close();
    this.said.set(text);
    this.toTop();
  }

  private toTop(): void {
    this.heading().nativeElement.focus();
  }
}
