import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CODE_MINUTES } from '../api/account';
import { LONGEST } from '../api/comments';
import { I18n } from '../i18n/i18n';

@Component({
  selector: 'app-help',
  host: { class: 'wrap' },
  imports: [RouterLink],
  template: `
    <h1>{{ t().helpTitle }}</h1>
    <p class="lead">{{ t().helpLead }}</p>
    <section class="help-part" aria-labelledby="numbers">
      <h2 id="numbers">{{ t().numbersTitle }}</h2>
      <ul class="numbers">
        @for (n of numbers(); track n.number) {
          <li>
            <a class="card" [href]="'tel:' + n.number"
              ><strong>{{ n.number }}</strong
              ><span>{{ n.name }}</span></a
            >
          </li>
        }
      </ul>
    </section>
    <section aria-labelledby="questions">
      <h2 id="questions">{{ t().questionsTitle }}</h2>
      <div class="asks">
        @for (q of questions(); track $index) {
          <details class="card" [open]="$first">
            <summary>{{ q.question }}</summary>
            <p>
              {{ q.answer }}
              @if (q.privacy) {
                <a routerLink="/privacy">{{ t().privacyLink }}</a>
              }
            </p>
          </details>
        }
      </div>
    </section>
  `,
})
export class Help {
  private readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly numbers = computed(() => [
    { number: '117', name: this.t().number117 },
    { number: '119', name: this.t().number119 },
    { number: '1990', name: this.t().number1990 },
    { number: '110', name: this.t().number110 },
  ]);
  protected readonly questions = computed<
    { question: string; answer: string; privacy?: boolean }[]
  >(() => [
    { question: this.t().q1, answer: this.t().a1 },
    { question: this.t().q2, answer: this.t().a2 },
    { question: this.t().q3, answer: this.t().a3 },
    { question: this.t().q4, answer: this.t().a4 },
    { question: this.t().q5, answer: this.t().a5, privacy: true },
    { question: this.t().q6, answer: this.t().a6 },
    { question: this.t().q8, answer: this.i18n.count(this.t().a8, CODE_MINUTES) },
    { question: this.t().q9, answer: this.t().a9 },
    { question: this.t().q10, answer: this.t().a10 },
    { question: this.t().q11, answer: this.t().a11 },
    { question: this.t().q12, answer: this.t().a12 },
    { question: this.t().q13, answer: this.t().a13 },
    { question: this.t().q14, answer: this.i18n.count(this.t().a14, LONGEST) },
    { question: this.t().q15, answer: this.t().a15 },
    { question: this.t().q16, answer: this.t().a16, privacy: true },
  ]);
}
