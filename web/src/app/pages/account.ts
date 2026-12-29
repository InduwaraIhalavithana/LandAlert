import '../shared/together';
import {
  Component,
  type ElementRef,
  Injector,
  afterNextRender,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Account as AccountState } from '../api/account';
import { I18n } from '../i18n/i18n';
import { AreaMap } from '../shared/area-map';
import { Field, allRight } from '../shared/field';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { SignInForm } from '../shared/sign-in-form';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';

/** The sign-in page for a guest, and the account itself for someone who is signed in. */
@Component({
  selector: 'app-account',
  host: { class: 'wrap' },
  imports: [AreaMap, Field, Icon, RouterLink, SignInForm, Trouble, Waiting],
  templateUrl: './account.html',
})
export class Account {
  protected readonly t = inject(I18n).t;
  protected readonly account = inject(AccountState);
  protected readonly send = sending();
  protected readonly deleting = signal(false);
  protected readonly secret = signal('');

  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly word = viewChild<Field>('word');

  protected toWarnings(): void {
    void this.router.navigateByUrl('/warnings');
  }

  protected leave(): void {
    this.send.run(this.account.signOut(), () => this.toTop());
  }

  protected openDelete(open: boolean): void {
    this.secret.set('');
    this.send.problem.set(undefined);
    this.deleting.set(open);
    if (open) afterNextRender(() => this.word()?.focus(), { injector: this.injector });
    else this.toTop();
  }

  protected deleteAll(): void {
    const word = this.word();
    if (!word || !allRight([word, !this.secret() && { text: 'noWord' }])) return;
    this.send.run(
      this.account.delete(this.secret()),
      () => {
        this.deleting.set(false);
        this.toTop();
      },
      () => this.secret.set(''),
    );
  }

  /** The button that was pressed is gone, so the keyboard and the screen reader go on from the heading. */
  private toTop(): void {
    this.secret.set('');
    this.heading().nativeElement.focus();
  }
}
