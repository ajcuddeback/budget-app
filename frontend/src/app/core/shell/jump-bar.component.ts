import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { Subject, catchError, debounceTime, distinctUntilChanged, of, switchMap } from 'rxjs';
import { ModalDirective } from '../../shared/components/modal.directive';
import { PayeeChoice } from '../../features/transactions/data/transaction.models';
import { TransactionsService } from '../../features/transactions/data/transactions.service';
import { AuthService } from '../auth.service';
import { I18nService } from '../i18n/i18n.service';
import { MessageKey } from '../i18n/messages';
import { TranslatePipe } from '../i18n/t.pipe';
import { PageAction } from './page-action';
import { MAIN_PLACES, PLACES, PlaceId, WEEKLY_PLACES, tabsFor } from './places';
import { ShellState } from './shell-state.service';

interface Choice {
  readonly id: string;
  readonly label: string;
  /** The place a tab belongs to, beside its name. */
  readonly hint: string | null;
  readonly path: string;
  readonly query: Record<string, string> | null;
}

interface Group {
  readonly label: MessageKey;
  readonly choices: readonly Choice[];
}

/** Pages a member reaches from inside Settings or Transactions, listed so they can be jumped to. */
const PAGES: readonly { path: string; label: MessageKey; place: PlaceId; admin?: true }[] = [
  { path: '/import', label: 'title.import', place: 'transactions' },
  { path: '/devices', label: 'title.devices', place: 'settings' },
  { path: '/categories', label: 'title.categories', place: 'settings' },
  { path: '/rules', label: 'title.rules', place: 'settings' },
  { path: '/whats-new', label: 'title.whatsNew', place: 'settings' },
  // The instance administrator's alone, as Admin is (0.8.2, Admin → Logs).
  { path: '/admin/logs', label: 'title.logs', place: 'settings', admin: true },
];

const ACTIONS: readonly { label: MessageKey; path: string; action: PageAction | null }[] = [
  { label: 'shell.addSpending', path: '/transactions', action: 'add' },
  { label: 'jump.move', path: '/transactions', action: 'move' },
  { label: 'jump.payCard', path: '/transactions', action: 'pay-card' },
  { label: 'jump.envelope', path: '/budget', action: 'envelope' },
  { label: 'jump.bill', path: '/bills', action: 'bill' },
  { label: 'jump.checkIn', path: '/check-in', action: null },
];

/** At most this many payee names, as the spec asks. */
const PAYEES = 10;

/**
 * The jump bar (recommendation 4, mobile-app.md): places, actions and payees from the keyboard.
 * Desktop web only; ⌘K, Ctrl K or `/` outside a text field opens it. An ARIA combobox over one
 * listbox: ↑ and ↓ move, Enter opens, Esc closes and gives focus back to where it was.
 */
@Component({
  selector: 'app-jump-bar',
  imports: [TranslatePipe, ModalDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(document:keydown)': 'shortcut($event)' },
  styleUrl: './jump-bar.component.css',
  template: `
    @if (shown()) {
      <dialog appModal class="jump" [attr.aria-label]="'jump.label' | t" (dismissed)="close()">
        <input
          autofocus
          class="input jump-input"
          type="text"
          role="combobox"
          autocomplete="off"
          spellcheck="false"
          aria-expanded="true"
          aria-controls="jump-list"
          aria-autocomplete="list"
          [attr.aria-label]="'jump.label' | t"
          [attr.aria-activedescendant]="activeId()"
          [placeholder]="'jump.open' | t"
          [value]="typed()"
          (input)="type($any($event.target).value)"
          (keydown)="move($event)"
        />
        <div id="jump-list" class="jump-list" role="listbox" [attr.aria-label]="'jump.label' | t">
          @for (group of groups(); track group.label) {
            <div role="group" class="jump-group" [attr.aria-label]="group.label | t">
              <div class="jump-group-label" aria-hidden="true">{{ group.label | t }}</div>
              @for (choice of group.choices; track choice.id) {
                <!-- eslint-disable-next-line @angular-eslint/template/click-events-have-key-events, @angular-eslint/template/interactive-supports-focus -- the keyboard reaches an option through the input's arrows (aria-activedescendant) -->
                <div
                  role="option"
                  class="jump-option"
                  [id]="choice.id"
                  [attr.aria-selected]="choice.id === activeId()"
                  (click)="go(choice)"
                  (mousemove)="hover(choice)"
                >
                  <span>{{ choice.label }}</span>
                  @if (choice.hint; as hint) {
                    <span class="jump-hint">{{ hint }}</span>
                  }
                </div>
              }
            </div>
          } @empty {
            <p class="jump-none" role="status">{{ 'jump.none' | t }}</p>
          }
        </div>
      </dialog>
    }
  `,
})
export class JumpBarComponent {
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  private readonly shell = inject(ShellState);
  private readonly i18n = inject(I18nService);
  private readonly transactions = inject(TransactionsService);

  protected readonly shown = signal(false);
  protected readonly typed = signal('');
  private readonly payees = signal<readonly PayeeChoice[]>([]);
  private readonly active = signal(0);
  private readonly lookups = new Subject<string>();

  /** Every place, tab and page this member may open, before filtering. */
  private readonly places = computed<readonly Choice[]>(() => {
    const offered = this.shell.audiences(this.auth.isInstanceAdmin());
    const t = (key: MessageKey) => this.i18n.t(key);
    const choices: Choice[] = [];
    for (const id of [...MAIN_PLACES, ...WEEKLY_PLACES, 'settings' as const]) {
      const place = PLACES[id];
      const tabs = tabsFor(id, offered);
      if (tabs.length === 0) {
        choices.push(choice(`place-${id}`, t(place.label), null, place.path));
      }
      for (const tab of tabs) {
        choices.push(choice(`tab${tab.path}`, t(tab.label), t(place.label), tab.path));
      }
    }
    for (const page of PAGES.filter((one) => !one.admin || this.auth.isInstanceAdmin())) {
      choices.push(
        choice(`page${page.path}`, t(page.label), t(PLACES[page.place].label), page.path),
      );
    }
    return choices;
  });

  private readonly actions = computed<readonly Choice[]>(() => {
    const role = this.auth.membership()?.role;
    if (role !== 'OWNER' && role !== 'MEMBER') {
      return [];
    }
    return ACTIONS.map((one) =>
      choice(
        `do-${one.action ?? 'check-in'}`,
        this.i18n.t(one.label),
        null,
        one.path,
        one.action ? { do: one.action } : null,
      ),
    );
  });

  protected readonly groups = computed<readonly Group[]>(() => {
    const words = this.typed().trim().toLocaleLowerCase();
    const matches = (one: Choice) =>
      words === '' || `${one.label} ${one.hint ?? ''}`.toLocaleLowerCase().includes(words);
    // By id: a payee's name never goes in the address (phase 3's decision 1).
    const payees = this.payees().map((payee) =>
      choice(
        `payee-${payee.id}`,
        payee.name,
        this.i18n.t('jump.payeeHint', { payee: payee.name }),
        '/transactions',
        { payeeId: payee.id },
      ),
    );
    return [
      { label: 'jump.places' as const, choices: this.places().filter(matches) },
      { label: 'jump.actions' as const, choices: this.actions().filter(matches) },
      { label: 'jump.payees' as const, choices: payees },
    ].filter((group) => group.choices.length > 0);
  });

  private readonly flat = computed(() => this.groups().flatMap((group) => group.choices));

  protected readonly activeId = computed(() => this.flat()[this.active()]?.id ?? null);

  constructor() {
    this.lookups
      .pipe(
        debounceTime(200),
        distinctUntilChanged(),
        switchMap((typed) =>
          typed.length < 2
            ? of([])
            : this.transactions.payeeChoices(typed).pipe(catchError(() => of([]))),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((found) => this.payees.set(found.slice(0, PAYEES)));
  }

  open(): void {
    if (!this.shown()) {
      this.type('');
      this.shown.set(true);
    }
  }

  protected close(): void {
    this.shown.set(false);
  }

  protected shortcut(event: KeyboardEvent): void {
    const chord = (event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k';
    const slash = event.key === '/' && !event.metaKey && !event.ctrlKey && !typing(event.target);
    if (!(chord || slash) || !this.auth.isAuthenticated() || !wide()) {
      return;
    }
    event.preventDefault();
    this.open();
  }

  protected type(value: string): void {
    this.typed.set(value);
    this.active.set(0);
    this.payees.set([]);
    this.lookups.next(value.trim());
  }

  protected move(event: KeyboardEvent): void {
    const count = this.flat().length;
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      if (count > 0) {
        const step = event.key === 'ArrowDown' ? 1 : -1;
        this.active.set((this.active() + step + count) % count);
        document.getElementById(this.activeId() ?? '')?.scrollIntoView({ block: 'nearest' });
      }
    } else if (event.key === 'Enter') {
      event.preventDefault();
      const chosen = this.flat()[this.active()];
      if (chosen) {
        this.go(chosen);
      }
    }
  }

  protected hover(chosen: Choice): void {
    this.active.set(this.flat().indexOf(chosen));
  }

  protected go(chosen: Choice): void {
    this.close();
    void this.router.navigate([chosen.path], { queryParams: chosen.query ?? {} });
  }
}

function choice(
  id: string,
  label: string,
  hint: string | null,
  path: string,
  query: Record<string, string> | null = null,
): Choice {
  return { id: `jump-${id.replace(/[^A-Za-z0-9-]/g, '-')}`, label, hint, path, query };
}

function typing(target: EventTarget | null): boolean {
  return (
    target instanceof HTMLElement &&
    (target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName))
  );
}

/** The jump bar is the desktop's: the sidebar it lives in is shown from 64 rem. */
function wide(): boolean {
  return matchMedia('(min-width: 64rem)').matches;
}
