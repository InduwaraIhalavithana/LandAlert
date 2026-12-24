import { Component, computed, inject } from '@angular/core';
import { I18n } from '../i18n/i18n';

@Component({
  selector: 'app-help',
  host: { class: 'wrap' },
  template: `
    <h1>{{ t().helpTitle }}</h1>
    <p class="lead">{{ t().helpLead }}</p>
    <div class="split even">
      <section aria-labelledby="numbers">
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
        @for (q of questions(); track $index) {
          <details class="card" [open]="$first">
            <summary>{{ q.question }}</summary>
            <p>{{ q.answer }}</p>
          </details>
        }
      </section>
    </div>
  `,
})
export class Help {
  protected readonly t = inject(I18n).t;
  protected readonly numbers = computed(() => [
    { number: '117', name: this.t().number117 },
    { number: '119', name: this.t().number119 },
    { number: '1990', name: this.t().number1990 },
    { number: '110', name: this.t().number110 },
  ]);
  protected readonly questions = computed(() => [
    { question: this.t().q1, answer: this.t().a1 },
    { question: this.t().q2, answer: this.t().a2 },
    { question: this.t().q3, answer: this.t().a3 },
    { question: this.t().q4, answer: this.t().a4 },
    { question: this.t().q5, answer: this.t().a5 },
  ]);
}
