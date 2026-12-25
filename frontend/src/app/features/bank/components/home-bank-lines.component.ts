import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { InboxLineComponent } from '../../../shared/components/inbox-line.component';
import { BankPairOverview, NO_PAIRS } from '../data/bank-pairs.models';
import { BankPairsService } from '../data/bank-pairs.service';

/**
 * Home's one quiet line (0.8.0 simplicity rule): what the bank matched on its own, counted once,
 * with Review (the "Needs you" page) and, for a member, Hide. Shown only when there is something,
 * so a household with no bank connection sees Home as it was. What needs an answer is counted in
 * the check-in card's "waiting on you", which the server counts (ADR-0082), never here as well.
 */
@Component({
  selector: 'app-home-bank-lines',
  imports: [InboxLineComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (matched() > 0) {
      <app-inbox-line
        [text]="matchedText()"
        link="/bank-connections/questions"
        [linkLabel]="i18n.t('bank.home.review')"
        [dismissLabel]="canWrite() ? i18n.t('bank.home.hide') : null"
        [busy]="hiding()"
        (dismissed)="hide()"
      />
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }
    :host:empty {
      display: none;
    }
  `,
})
export class HomeBankLinesComponent {
  protected readonly i18n = inject(I18nService);
  private readonly auth = inject(AuthService);
  private readonly pairs = inject(BankPairsService);
  private readonly overview = signal<BankPairOverview>(NO_PAIRS);
  protected readonly hiding = signal(false);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly matched = computed(() => this.overview().paired.length);
  protected readonly matchedText = computed(() =>
    this.i18n.t(this.matched() === 1 ? 'bank.home.matchedOne' : 'bank.home.matched', {
      count: this.matched(),
    }),
  );

  constructor() {
    void this.load();
  }

  /** Any failure, an older server's or one without bank connections, draws nothing. */
  private async load(): Promise<void> {
    try {
      this.overview.set(await firstValueFrom(this.pairs.overview()));
    } catch {
      this.overview.set(NO_PAIRS);
    }
  }

  protected async hide(): Promise<void> {
    this.hiding.set(true);
    try {
      await firstValueFrom(this.pairs.dismiss(this.overview().paired.map((one) => one.id)), {
        defaultValue: null,
      });
    } catch {
      // Hiding a line is a convenience: a failure leaves it showing, which is true.
    } finally {
      this.hiding.set(false);
      await this.load();
    }
  }
}
