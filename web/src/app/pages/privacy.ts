import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';

@Component({
  selector: 'app-privacy',
  host: { class: 'wrap' },
  imports: [Icon, RouterLink],
  template: `
    <h1>{{ t().privacyTitle }}</h1>
    <p class="lead">{{ t().privacyLead }}</p>
    <ul class="facts">
      @for (fact of facts(); track fact.icon) {
        <li class="card">
          <app-icon [name]="fact.icon" />
          <h2>{{ fact.name }}</h2>
          <p>{{ fact.text }}</p>
        </li>
      }
    </ul>
    <p class="buttons">
      <a class="button" routerLink="/account">{{ t().accountTitle }}</a>
      <a class="button second" routerLink="/help">{{ t().navHelp }}</a>
    </p>
  `,
})
export class Privacy {
  protected readonly t = inject(I18n).t;
  protected readonly facts = computed(() => [
    { icon: 'eye-off', name: this.t().privGuest, text: this.t().privGuestText },
    { icon: 'person', name: this.t().privAccount, text: this.t().privAccountText },
    { icon: 'alert', name: this.t().privPosts, text: this.t().privPostsText },
    { icon: 'people', name: this.t().privVotes, text: this.t().privVotesText },
    { icon: 'comment', name: this.t().privComments, text: this.t().privCommentsText },
    { icon: 'mail', name: this.t().privNotify, text: this.t().privNotifyText },
    { icon: 'no-signal', name: this.t().privKept, text: this.t().privKeptText },
    { icon: 'map', name: this.t().privMap, text: this.t().privMapText },
    { icon: 'lock', name: this.t().privMisuse, text: this.t().privMisuseText },
    { icon: 'bin', name: this.t().privDelete, text: this.t().privDeleteText },
  ]);
}
