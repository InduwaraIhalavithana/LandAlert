import { DOCUMENT, Component, DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Reports } from '../api/reports';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';

/** Something done on one page that the next page tells, such as "your warning is on the map". */
@Injectable({ providedIn: 'root' })
export class Done {
  readonly text = signal<keyof Messages | undefined>(undefined);
  private readonly reports = inject(Reports);
  private readonly router = inject(Router);
  private readonly page = inject(DOCUMENT);

  /** Reads the list again, so the next page shows the change, then goes there. Not if the person went elsewhere meanwhile. */
  async next(path: () => string, text: keyof Messages): Promise<void> {
    const here = this.router.url;
    await this.reports.refresh();
    if (this.router.url !== here) return;
    await this.router.navigateByUrl(path());
    this.text.set(text);
    // The button that was pressed is gone, so the keyboard goes on from the message.
    setTimeout(() => this.page.getElementById('said')?.focus());
  }
}

/** Says it once: it is gone with the page. */
@Component({
  selector: 'app-said',
  imports: [Icon],
  template: `
    <div role="status">
      @if (done.text(); as text) {
        <p class="card said" id="said" tabindex="-1"><app-icon name="check" />{{ t()[text] }}</p>
      }
    </div>
  `,
})
export class Said {
  protected readonly done = inject(Done);
  protected readonly t = inject(I18n).t;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.done.text.set(undefined));
  }
}
