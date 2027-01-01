import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

/** One of an inbox item's answers. `label` is already in the reader's words. */
export interface InboxAction {
  id: string;
  label: string;
  primary?: boolean;
}

let nextId = 0;

/**
 * One thing in "Needs you": a title, one line of detail and at most two answers (the 0.8.0
 * simplicity rule). Any feature that asks the person to decide something uses this shape, so the
 * inbox reads the same whoever asks. Anything more (a list to choose from) is projected inside and
 * shown only once asked for. A reader who may not answer sees no buttons, and so no note.
 *
 * The redesign's card (bank-connections.md, *Needs you*): an avatar or icon projected with the
 * `inboxLead` attribute, the amount at the right, and under the answers one line saying what the
 * tap moves, tied to the primary answer with `aria-describedby`.
 */
@Component({
  // On the `<li>` itself, so the list holds list items and nothing between (axe: list, listitem).
  // An element selector would put a custom element between the list and its items.
  // eslint-disable-next-line @angular-eslint/component-selector -- see the two lines above
  selector: 'li[app-inbox-item]',
  host: { class: 'inbox-item', '[attr.aria-labelledby]': 'titleId' },
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="inbox-head">
      <ng-content select="[inboxLead]" />
      <div class="inbox-main">
        <div class="inbox-words">
          <p class="inbox-title" [id]="titleId" dir="auto">{{ title() }}</p>
          @if (detail()) {
            <p class="inbox-detail" dir="auto">{{ detail() }}</p>
          }
        </div>
        @if (amount(); as figure) {
          <p class="inbox-amount">{{ figure }}</p>
        }
      </div>
    </div>
    @if (shownActions().length > 0) {
      <div class="cluster">
        @for (action of shownActions(); track action.id) {
          <button
            type="button"
            class="btn"
            [class.btn-primary]="action.primary"
            [class.btn-secondary]="!action.primary"
            [disabled]="busy()"
            [attr.aria-describedby]="action.primary ? primaryDescribedBy() : titleId"
            (click)="acted.emit(action.id)"
          >
            {{ action.label }}
          </button>
        }
      </div>
      @if (note(); as line) {
        <p class="inbox-note" [id]="noteId" dir="auto">{{ line }}</p>
      }
    }
    <ng-content />
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
      padding: var(--space-4);
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
    }
    :host:not(:last-child) {
      margin-block-end: var(--space-3);
    }
    .inbox-head {
      display: flex;
      align-items: flex-start;
      gap: var(--space-3);
    }
    /* The amount sits after the words while they have 12rem, and under them when not. */
    .inbox-main {
      display: flex;
      flex: 1;
      flex-wrap: wrap;
      gap: 0 var(--space-3);
      min-inline-size: 0;
    }
    .inbox-words {
      flex: 1 1 12rem;
      min-inline-size: 0;
    }
    p {
      margin: 0;
      overflow-wrap: anywhere;
    }
    .inbox-title {
      font-size: var(--text-body-lg);
      font-weight: var(--weight-bold);
    }
    .inbox-detail {
      color: var(--ink-2);
      font-size: var(--text-small);
    }
    .inbox-amount {
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
      white-space: nowrap;
    }
    .inbox-note {
      color: var(--ink-3);
      font-size: var(--text-small);
    }
  `,
})
export class InboxItemComponent {
  readonly title = input.required<string>();
  readonly detail = input<string | null>(null);
  /** The figure the question is about, already formatted: *"$184.60"*. */
  readonly amount = input<string | null>(null);
  /** At most two are shown. */
  readonly actions = input<readonly InboxAction[]>([]);
  /** What the primary answer moves, in one line: *"'Mark paid' takes $118.00 from Checking."* */
  readonly note = input<string | null>(null);
  readonly canAnswer = input(false);
  readonly busy = input(false);

  readonly acted = output<string>();

  protected readonly titleId = `inbox-item-${nextId}`;
  protected readonly noteId = `inbox-note-${nextId++}`;

  protected readonly primaryDescribedBy = computed(() =>
    this.note() ? `${this.titleId} ${this.noteId}` : this.titleId,
  );

  protected readonly shownActions = computed(() =>
    this.canAnswer() ? this.actions().slice(0, 2) : [],
  );
}
