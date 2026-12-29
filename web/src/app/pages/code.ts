import '../shared/together';
import {
  Component,
  type ElementRef,
  afterNextRender,
  Injector,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Account, CODE_MINUTES, type Purpose } from '../api/account';
import { I18n } from '../i18n/i18n';
import { AreaMap } from '../shared/area-map';
import { Field, allRight, badEmail, weakWord } from '../shared/field';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';

/** Making an account and choosing a new password are the same two steps: ask for a code, then use it. */
@Component({
  selector: 'app-code',
  host: { class: 'wrap' },
  imports: [AreaMap, Field, Icon, RouterLink, Trouble, Waiting],
  templateUrl: './code.html',
})
export class Code {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly account = inject(Account);
  protected readonly purpose = inject(ActivatedRoute).snapshot.data['purpose'] as Purpose;
  protected readonly signUp = this.purpose === 'signUp';

  protected readonly step = signal<1 | 2>(1);
  /** How many codes were asked for on this page, so that a new one is also said. */
  protected readonly sent = signal(0);
  protected readonly address = signal('');
  protected readonly digits = signal('');
  protected readonly secret = signal('');
  protected readonly send = sending();
  protected readonly how = computed(() =>
    this.i18n.count(this.signUp ? this.t().codeMailSignUp : this.t().codeMailReset, CODE_MINUTES),
  );

  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly email = viewChild<Field>('email');
  private readonly code = viewChild<Field>('code');
  private readonly word = viewChild<Field>('word');

  /** Also used for a new code in step 2. The answer is the same whether the address has an account or not. */
  protected ask(): void {
    if (!this.emailRight()) return;
    this.send.run(
      this.account.sendCode(this.purpose, this.address().trim(), this.i18n.language()),
      () => {
        this.sent.update((n) => n + 1);
        this.digits.set('');
        this.go(2);
      },
    );
  }

  /** After a reload the page has forgotten the first step, but the code in the mail still works. */
  protected haveCode(): void {
    if (this.emailRight()) this.go(2);
  }

  protected go(step: 1 | 2): void {
    if (step === 1) this.sent.set(0);
    this.send.problem.set(undefined);
    this.step.set(step);
    afterNextRender(() => (step === 1 ? this.email() : this.code())?.focus(), {
      injector: this.injector,
    });
  }

  protected finish(): void {
    const code = this.code();
    const word = this.word();
    if (!code || !word) return;
    const digits = this.digits().replace(/\s/g, '');
    const right = allRight(
      [code, !/^[0-9]{6}$/.test(digits) && { text: 'badCode' }],
      [word, weakWord(this.secret())],
    );
    if (!right) return;
    const email = this.address().trim();
    if (this.signUp)
      this.send.run(this.account.signUp(email, digits, this.secret()), () =>
        this.router.navigateByUrl('/warnings'),
      );
    else
      this.send.run(this.account.resetPassword(email, digits, this.secret()), () =>
        this.router.navigateByUrl('/account'),
      );
  }

  private emailRight(): boolean {
    const field = this.email();
    return !field || allRight([field, badEmail(this.address())]);
  }
}
