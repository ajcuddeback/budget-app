import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { IconComponent } from '../../../shared/components/icon.component';
import { NeedsYouStore } from '../../needs-you/data/needs-you.store';

/**
 * Home's matched line (`dashboard.md`, *Full-width lines*): what was matched on its own, counted
 * once: transfers and card payments the bank matcher paired (ADR-0082) and bills marked paid by
 * their statement name (#163). **Review** opens *Needs you*, which lists both with Undo; **Hide**,
 * for a member, clears both. Drawn only when there is something.
 */
@Component({
  selector: 'app-matched-line',
  imports: [IconComponent, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (count() > 0) {
      <div class="matched-line" role="status">
        <app-icon class="mascot" name="mascot-wink" />
        <div class="text">
          <p class="title">{{ title() }}</p>
          @if (names(); as said) {
            <p class="small" dir="auto">{{ said }}</p>
          }
        </div>
        <span class="cluster">
          <a class="btn btn-secondary btn-small" routerLink="/needs-you">
            {{ 'bank.home.review' | t }}
          </a>
          @if (canWrite()) {
            <button
              type="button"
              class="btn btn-ghost btn-small"
              [disabled]="hiding()"
              (click)="hide()"
            >
              {{ 'bank.home.hide' | t }}
            </button>
          }
        </span>
      </div>
    }
  `,
  styles: `
    .matched-line {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-3);
      padding: var(--space-3) var(--space-4);
      border-radius: var(--radius-lg);
      background: var(--surface);
      box-shadow: var(--shadow-1), var(--ring-card);
    }
    .mascot {
      flex: none;
      font-size: var(--mascot-sm);
    }
    .text {
      flex: 1 1 12rem;
    }
    .text p {
      margin: 0;
    }
    .title {
      font-weight: var(--weight-bold);
    }
    .small {
      color: var(--ink-2);
    }
  `,
})
export class MatchedLineComponent {
  private readonly i18n = inject(I18nService);
  private readonly store = inject(NeedsYouStore);

  readonly canWrite = input(false);

  protected readonly hiding = signal(false);
  private readonly paired = computed(() => this.store.bank.pairs().paired);
  private readonly marked = computed(() => this.store.bills.marked());
  protected readonly count = computed(() => this.paired().length + this.marked().length);

  protected readonly title = computed(() =>
    this.i18n.t(this.count() === 1 ? 'bank.home.matchedOne' : 'bank.home.matched', {
      count: this.count(),
    }),
  );

  /** "Rent and Cleaner are marked paid.": at most two names, then how many more. */
  protected readonly names = computed(() => {
    const names = this.marked().map((mark) => mark.billName);
    const [first, second] = names;
    if (!first) {
      return null;
    }
    if (!second) {
      return this.i18n.t('home.matched.namesOne', { name: first });
    }
    return names.length === 2
      ? this.i18n.t('home.matched.namesTwo', { first, second })
      : this.i18n.t('home.matched.namesMore', { first, second, count: names.length - 2 });
  });

  /** A convenience: a failure leaves the line showing, which is true. */
  protected async hide(): Promise<void> {
    this.hiding.set(true);
    try {
      await Promise.all([this.store.bank.dismissPaired(), this.store.bills.reviewed()]);
    } finally {
      this.hiding.set(false);
    }
  }
}
