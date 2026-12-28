import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { IconName } from '../../../shared/components/icons.generated';
import { CorrectBalanceComponent } from '../../accounts/components/correct-balance.component';
import {
  Account,
  BalanceCorrectionPreview,
  BalanceCorrectionRequest,
} from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { localToday } from '../../accounts/data/card.models';

/** How long a pause in typing is before the correction's figures are asked for. */
const PREVIEW_DEBOUNCE_MS = 350;

/** An account as `GET /api/accounts` sends it, with the newest-activity day once it is sent. */
export type HandAccount = Account & {
  /** The newest transaction or correction (API gap 3); absent from a server that does not send it. */
  readonly lastActivityOn?: string | null;
};

const TYPE_ICON: Readonly<Partial<Record<string, IconName>>> = {
  CHECKING: 'bank',
  SAVINGS: 'piggy',
  CREDIT_CARD: 'card',
  CASH: 'wallet',
  INVESTMENT: 'chart',
};

/** What a kept-by-hand account offers: a statement to import, or a balance to set. */
export function handAction(account: Pick<Account, 'type'>): 'import' | 'update' {
  return account.type === 'CHECKING' || account.type === 'CREDIT_CARD' ? 'import' : 'update';
}

/**
 * **Kept by hand**: the open accounts no bank keeps, each with the way to bring it up to date —
 * Import a statement (checking, cards) or Update the balance (savings, cash: Correct balance,
 * which records one correction so the balance matches). A `VIEWER` reads the list and is offered
 * neither.
 */
@Component({
  selector: 'app-kept-by-hand',
  imports: [
    RouterLink,
    TranslatePipe,
    DateOnlyPipe,
    AvatarComponent,
    IconComponent,
    CorrectBalanceComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .row {
      flex-wrap: nowrap;
      justify-content: flex-start;
      gap: var(--space-3);
    }
  `,
  template: `
    @if (accounts().length > 0) {
      <section class="card" aria-labelledby="bank-by-hand-heading">
        <h2 class="card-title" id="bank-by-hand-heading">{{ 'bank.byHand.heading' | t }}</h2>
        <p class="card-note">{{ 'bank.byHand.lede' | t }}</p>
        @if (notice()) {
          <div class="alert alert-success" role="status">
            <p>{{ 'accounts.correctBalance.saved' | t }}</p>
          </div>
        }
        <ul class="rows">
          @for (account of accounts(); track account.id) {
            <li class="row">
              <app-avatar [name]="account.name" [icon]="icon(account)" size="sm" />
              <div class="row-main">
                <span class="row-title" dir="auto">{{ account.name }}</span>
                @if (account.lastActivityOn; as day) {
                  &ngsp;
                  <span class="row-sub">
                    {{ 'bank.byHand.updated' | t: { date: (day | dateOnly) } }}
                  </span>
                }
              </div>
              @if (canWrite()) {
                @if (action(account) === 'import') {
                  <a
                    class="btn btn-ghost btn-small"
                    routerLink="/import"
                    [queryParams]="{ accountId: account.id }"
                  >
                    <app-icon name="upload" />
                    {{ 'bank.byHand.import' | t }}
                    <span class="visually-hidden">{{ account.name }}</span>
                  </a>
                } @else {
                  <button type="button" class="btn btn-ghost btn-small" (click)="open(account)">
                    {{ 'bank.byHand.update' | t }}
                    <span class="visually-hidden">{{ account.name }}</span>
                  </button>
                }
              }
            </li>
          }
        </ul>
      </section>
    }

    @if (correcting(); as target) {
      <app-correct-balance
        [account]="target"
        [today]="today"
        [preview]="preview()"
        [previewing]="previewing()"
        [previewError]="previewError()"
        [alreadyMatches]="matches()"
        [busy]="busy()"
        [error]="error()"
        (inputsChanged)="ask($event)"
        (submitted)="save($event)"
        (closed)="close()"
      />
    }
  `,
})
export class KeptByHandComponent {
  private readonly service = inject(AccountsService);

  readonly canWrite = input(false);

  protected readonly today = localToday();
  private readonly all = signal<readonly HandAccount[]>([]);
  protected readonly accounts = computed(() =>
    this.all().filter((account) => !account.archived && !account.bank),
  );

  protected readonly correcting = signal<HandAccount | null>(null);
  protected readonly preview = signal<BalanceCorrectionPreview | null>(null);
  protected readonly previewing = signal(false);
  protected readonly previewError = signal<ApiError | null>(null);
  protected readonly matches = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly notice = signal(false);
  private ticket = 0;
  private timer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
    void this.read();
  }

  protected action(account: HandAccount): 'import' | 'update' {
    return handAction(account);
  }

  protected icon(account: HandAccount): IconName {
    return TYPE_ICON[account.type] ?? 'wallet';
  }

  /** The list is a convenience here: a failure shows nothing rather than an error on Banks. */
  private async read(): Promise<void> {
    try {
      this.all.set((await firstValueFrom(this.service.list(false))).content);
    } catch {
      this.all.set([]);
    }
  }

  protected open(account: HandAccount): void {
    this.notice.set(false);
    this.error.set(null);
    this.reset();
    this.correcting.set(account);
  }

  protected close(): void {
    this.ticket += 1;
    clearTimeout(this.timer);
    this.correcting.set(null);
    this.reset();
  }

  private reset(): void {
    this.preview.set(null);
    this.previewing.set(false);
    this.previewError.set(null);
    this.matches.set(false);
  }

  /** The form changed: forget the old figures at once, ask for new ones once typing pauses. */
  protected ask(request: BalanceCorrectionRequest | null): void {
    const account = this.correcting();
    const ticket = ++this.ticket;
    clearTimeout(this.timer);
    this.reset();
    if (!account || !request) {
      return;
    }
    this.previewing.set(true);
    this.timer = setTimeout(
      () => void this.fetch(account.id, request, ticket),
      PREVIEW_DEBOUNCE_MS,
    );
  }

  private async fetch(
    id: string,
    request: BalanceCorrectionRequest,
    ticket: number,
  ): Promise<void> {
    try {
      const preview = await firstValueFrom(this.service.previewCorrection(id, request));
      if (ticket === this.ticket) {
        this.preview.set(preview);
      }
    } catch (thrown) {
      if (ticket === this.ticket) {
        this.previewError.set(asApiError(thrown));
      }
    } finally {
      if (ticket === this.ticket) {
        this.previewing.set(false);
      }
    }
  }

  protected async save(request: BalanceCorrectionRequest): Promise<void> {
    const account = this.correcting();
    if (!account || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.service.correctBalance(account.id, request));
      this.close();
      this.notice.set(true);
      await this.read();
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 422 && error.code === 'balance-already-matches') {
        this.matches.set(true);
      } else {
        this.error.set(error);
      }
    } finally {
      this.busy.set(false);
    }
  }
}
