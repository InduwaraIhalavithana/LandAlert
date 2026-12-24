import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { divisionsResource } from '../api/divisions';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';

@Component({ selector: 'app-home', imports: [RouterLink, Icon], templateUrl: './home.html' })
export class Home {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly divisions = divisionsResource();
}
