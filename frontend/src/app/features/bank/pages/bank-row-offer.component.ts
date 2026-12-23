import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { BankLeg, BankRowCandidate } from '../data/bank.models';
import { BankService } from '../data/bank.service';

/** How long typing rests before the bank's rows are asked for again. */
const SETTLES_AFTER_MS = 300;

interface Offer {
  leg: BankLeg;
  candidates: readonly BankRowCandidate[];
}

let nextId = 0;

/**
 * **Use the bank's row** (rule 30): beside an action that records money, the synced rows that
 * could be it, the closest one preselected. It fetches for itself, so every money sheet offers it
 * the same way. It asks whenever the household has a bank connection, linked account or not, and
 * the server decides which rows are eligible. No candidates, an older server or a failed request
 * show nothing, and the action records a row as it always has.
 *
 * `looking` is true while rows are being asked for: the sheet holds Save until then, or a quick
 * tap would record a second copy of a row the bank already brought in. A household without a
 * connection is never held.
 */
@Component({
  selector: 'app-bank-row-offer',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @for (view of views(); track $index; let i = $index) {
      @if (view.candidates.length > 0) {
        <fieldset class="offer">
          <legend class="field-label">
            @if (views().length > 1) {
              {{ 'bank.row.headingFor' | t: { account: view.accountName } }}
            } @else {
              {{ 'bank.row.heading' | t }}
            }
          </legend>
          @for (row of view.candidates; track row.token) {
            <label class="checkbox choice">
              <input
                type="radio"
                [name]="name + i"
                [checked]="view.picked === row.token"
                (change)="pick(i, row.token)"
              />
              <span class="choice-text">
                <span>{{
                  'bank.row.use'
                    | t
                      : {
                          amount: (size(row.amount) | money: row.currency),
                          date: (row.date | dateOnly),
                        }
                }}</span>
                @if (row.payeeName || row.note) {
                  <span class="small muted" dir="auto">{{ row.payeeName ?? row.note }}</span>
                }
              </span>
            </label>
          }
          <label class="checkbox choice">
            <input
              type="radio"
              [name]="name + i"
              [checked]="view.picked === ''"
              (change)="pick(i, '')"
            />
            {{ 'bank.row.recordNew' | t }}
          </label>
        </fieldset>
      }
    }
  `,
  styles: `
    :host {
      display: contents;
    }
    .offer {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      margin: 0;
      padding: var(--space-3);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-sm);
    }
    .choice {
      align-items: flex-start;
    }
    .choice input {
      inline-size: 1.25rem;
      block-size: 1.25rem;
      margin: 0;
      flex: none;
      accent-color: var(--color-primary);
    }
    .choice-text {
      display: flex;
      flex-direction: column;
      min-inline-size: 0;
      overflow-wrap: anywhere;
    }
  `,
})
export class BankRowOfferComponent {
  private readonly service = inject(BankService);

  /** The legs about to be saved; empty while the form cannot say. */
  readonly legs = input.required<readonly BankLeg[]>();
  /** The sheet's refusal: `bank-match-stale` asks again. */
  readonly error = input<ApiError | null>(null);

  /** The chosen rows' tokens; empty records new rows. */
  readonly tokens = output<readonly string[]>();
  readonly looking = output<boolean>();
  /**
   * Whether any bank row is on screen. With no token chosen it means the person was shown the
   * bank's row and is recording a new one: the sheet then sends `bankRowsDeclined` (rule 28a).
   */
  readonly offered = output<boolean>();

  protected readonly name = `bank-row-${nextId++}-`;
  private readonly offers = signal<readonly Offer[]>([]);
  private readonly picks = signal<readonly string[]>([]);
  private ticket = 0;
  private asked = false;
  /** Whether there is a connection, once known; asked once a sheet. */
  private connected: boolean | undefined;
  private connection: Promise<boolean> | undefined;
  private timer: ReturnType<typeof setTimeout> | undefined;

  /** What is asked, so an unchanged form asks nothing twice. */
  private readonly key = computed(() =>
    this.legs()
      .map((one) => `${one.accountId}|${one.amount}|${one.date}`)
      .join(';'),
  );

  /** A row chosen for one leg is not offered to another. */
  protected readonly views = computed(() => {
    const offers = this.offers();
    const picks = this.picks();
    const rowOf = (token: string) =>
      offers.flatMap((offer) => offer.candidates).find((row) => row.token === token);
    return offers.map((offer, index) => {
      const elsewhere = new Set(
        picks.filter((_, at) => at !== index).map((token) => rowOf(token)?.transactionId),
      );
      return {
        accountName: offer.leg.accountName ?? '',
        picked: picks[index] ?? '',
        candidates: offer.candidates.filter((row) => !elsewhere.has(row.transactionId)),
      };
    });
  });

  constructor() {
    effect(() => {
      this.key();
      untracked(() => this.ask());
    });
    effect(() => {
      if (this.error()?.code === 'bank-match-stale') {
        untracked(() => this.ask());
      }
    });
  }

  private ask(): void {
    const legs = this.legs();
    const ticket = ++this.ticket;
    clearTimeout(this.timer);
    this.offers.set([]);
    this.picks.set([]);
    this.tokens.emit([]);
    this.offered.emit(false);
    if (legs.length === 0) {
      this.looking.emit(false);
      return;
    }
    if (legs.some((one) => one.linked) || this.connected) {
      this.schedule(legs, ticket);
      return;
    }
    this.looking.emit(false);
    if (this.connected === undefined) {
      void this.askIfConnected(legs, ticket);
    }
  }

  /** With no linked account in the action, only the connections say whether to ask. */
  private async askIfConnected(legs: readonly BankLeg[], ticket: number): Promise<void> {
    this.connection ??= this.service.hasConnection();
    this.connected = await this.connection;
    if (this.connected && ticket === this.ticket) {
      this.schedule(legs, ticket);
    }
  }

  private schedule(legs: readonly BankLeg[], ticket: number): void {
    this.looking.emit(true);
    // The first answer is wanted at once: the sheet opens with its figures filled in.
    const wait = this.asked ? SETTLES_AFTER_MS : 0;
    this.asked = true;
    this.timer = setTimeout(() => void this.fetch(legs, ticket), wait);
  }

  private async fetch(legs: readonly BankLeg[], ticket: number): Promise<void> {
    let offers: Offer[];
    try {
      const found = await firstValueFrom(this.service.candidates(legs));
      offers = legs.map((one, i) => ({ leg: one, candidates: found.legs[i]?.candidates ?? [] }));
    } catch {
      offers = [];
    }
    if (ticket !== this.ticket) {
      return;
    }
    const used = new Set<string>();
    const picks = offers.map((offer) => {
      const first = offer.candidates.find((row) => !used.has(row.transactionId));
      if (first) used.add(first.transactionId);
      return first?.token ?? '';
    });
    this.offers.set(offers);
    this.picks.set(picks);
    this.emit();
    this.offered.emit(offers.some((offer) => offer.candidates.length > 0));
    this.looking.emit(false);
  }

  /** "Use the $120.00 from the bank": the action already says which way the money goes. */
  protected size(amount: string): string {
    return amount.replace(/^-/, '');
  }

  protected pick(index: number, token: string): void {
    this.picks.update((all) => all.map((one, at) => (at === index ? token : one)));
    this.emit();
  }

  private emit(): void {
    this.tokens.emit(this.picks().filter((token) => token !== ''));
  }
}
