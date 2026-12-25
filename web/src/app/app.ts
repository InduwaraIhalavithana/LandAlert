import { Component, computed, effect, inject } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { Account } from './api/account';
import { I18n, LANGUAGES } from './i18n/i18n';
import type { Messages } from './i18n/en';
import { Icon } from './shared/icon';
import { Theme } from './shared/theme';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, Icon],
  templateUrl: './app.html',
})
export class App {
  protected readonly i18n = inject(I18n);
  protected readonly theme = inject(Theme);
  protected readonly account = inject(Account);
  protected readonly t = this.i18n.t;
  protected readonly languages = LANGUAGES.map((code) => ({
    code,
    name: { en: 'English', si: 'සිංහල', ta: 'தமிழ்' }[code],
  }));

  private readonly router = inject(Router);
  private readonly title = inject(Title);
  private readonly titleKey = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map(() => this.router.routerState.snapshot.root.firstChild?.data['title'] as keyof Messages),
    ),
  );
  private readonly pageTitle = computed(() => {
    const key = this.titleKey();
    const site = this.t().brandStart + this.t().brandEnd;
    return key ? `${this.t()[key]} | ${site}` : `${site} | ${this.t().homeTitle}`;
  });

  constructor() {
    effect(() => this.title.setTitle(this.pageTitle()));
  }
}
