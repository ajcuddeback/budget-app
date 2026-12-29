import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { BankMatchedListComponent } from '../../bank/components/matched-list.component';
import { BankQuestionsStore } from '../../bank/data/bank-questions.store';
import { BillMarksListComponent } from '../../bills/components/bill-marks-list.component';
import { BillMatchesStore } from '../../bills/data/bill-matches.store';
import { HandledFooterComponent } from '../components/handled-footer.component';
import { NeedsYouListComponent } from '../components/needs-you-list.component';
import { NeedsYouStore } from '../data/needs-you.store';

/**
 * *Needs you* (`bank-connections.md`, *Redesign (A)*): every question Nightjar Budget could not
 * settle, one tap each, then what it matched on its own with Undo, then "Everything else is
 * handled." Listed whether or not bank connections are in use: bill suggestions and rows with no
 * category need no bank.
 */
@Component({
  selector: 'app-needs-you-page',
  imports: [
    BankMatchedListComponent,
    BillMarksListComponent,
    ErrorAlertComponent,
    HandledFooterComponent,
    NeedsYouListComponent,
    TranslatePipe,
  ],
  providers: [NeedsYouStore, BankQuestionsStore, BillMatchesStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack needs-you">
      <div>
        <h1 class="page-title">{{ 'needsYou.title' | t }}</h1>
        <p class="page-lede">{{ 'needsYou.lede' | t }}</p>
      </div>

      @if (!store.loaded()) {
        <div class="shapes" role="status" [attr.aria-label]="'common.loading' | t">
          <div class="shape"></div>
          <div class="shape"></div>
          <div class="shape"></div>
        </div>
      } @else {
        <!-- A failed read hides only its own kind: the rest are still listed below it. -->
        @if (bank.loadError() ?? bills.loadError(); as failure) {
          <app-error-alert [error]="failure" />
          <div>
            <button type="button" class="btn btn-secondary" (click)="store.load()">
              {{ 'common.retry' | t }}
            </button>
          </div>
        }
        @if (store.count() > 0 || store.saying()) {
          <section
            class="card"
            [attr.aria-labelledby]="store.count() > 0 ? 'needs-you-count' : null"
          >
            @if (store.count() > 0) {
              <h2 class="card-title" id="needs-you-count">{{ countText() }}</h2>
            }
            @if (!canWrite()) {
              <p class="card-note">{{ 'needsYou.readOnly' | t }}</p>
            }
            <app-needs-you-list [canWrite]="canWrite()" />
            @if (bank.hidden() > 0) {
              <p class="field-hint">{{ 'bank.questions.more' | t: { count: bank.hidden() } }}</p>
            }
          </section>
        }

        @if (bank.pairs().paired.length > 0 || bills.marked().length > 0) {
          <section class="card" aria-labelledby="needs-you-done">
            <div class="card-head">
              <h2 class="card-title" id="needs-you-done">{{ 'needsYou.done.title' | t }}</h2>
              @if (canWrite()) {
                <button
                  type="button"
                  class="btn btn-ghost btn-small"
                  [disabled]="bills.busyId() !== null || bank.busyId() !== null"
                  (click)="hideAll()"
                >
                  {{ 'needsYou.done.hideAll' | t }}
                </button>
              }
            </div>
            <p class="card-note">{{ 'needsYou.done.lede' | t }}</p>
            <app-bank-matched-list
              [notices]="bank.pairs().paired"
              [canAnswer]="canWrite()"
              [busyId]="bank.busyId()"
              (undone)="bank.undoPair($event)"
            />
            <app-bill-marks-list
              [marks]="bills.marked()"
              [currency]="bills.currency()"
              [canAnswer]="canWrite()"
              [busyId]="bills.busyId()"
              (undone)="bills.undo($event)"
            />
          </section>
        }

        <app-handled-footer [lastCheck]="store.lastCheck()" [nextCheck]="store.nextCheck()" />
      }
    </div>
  `,
  styles: `
    .needs-you {
      max-inline-size: 48rem;
    }
    .card-head {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      justify-content: space-between;
      gap: var(--space-2);
    }
    .shapes {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }
    .shape {
      block-size: calc(var(--touch-lg) * 2);
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
    }
  `,
})
export class NeedsYouPage {
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  protected readonly store = inject(NeedsYouStore);
  protected readonly bank = inject(BankQuestionsStore);
  protected readonly bills = inject(BillMatchesStore);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly countText = computed(() => {
    const count = this.store.count();
    return count === 1
      ? this.i18n.t('needsYou.countOne')
      : this.i18n.t('needsYou.count', { count });
  });

  constructor() {
    void this.auth.ensureLoaded().then(() => this.store.load());
  }

  /** Done: what was matched leaves this list and Home's line (the existing dismiss and reviewed). */
  protected async hideAll(): Promise<void> {
    await Promise.all([this.bank.dismissPaired(), this.bills.reviewed()]);
  }
}
