import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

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
 * shown only once asked for. A reader who may not answer sees no buttons.
 */
@Component({
  // On the `<li>` itself, so the list holds list items and nothing between (axe: list, listitem).
  // An element selector would put a custom element between the list and its items.
  // eslint-disable-next-line @angular-eslint/component-selector -- see the two lines above
  selector: 'li[app-inbox-item]',
  host: { class: 'inbox-item', '[attr.aria-labelledby]': 'titleId' },
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p class="inbox-title" [id]="titleId">{{ title() }}</p>
    @if (detail()) {
      <p class="inbox-detail small muted" dir="auto">{{ detail() }}</p>
    }
    @if (canAnswer() && actions().length > 0) {
      <div class="cluster">
        @for (action of actions().slice(0, 2); track action.id) {
          <button
            type="button"
            class="btn btn-small"
            [class.btn-primary]="action.primary"
            [class.btn-secondary]="!action.primary"
            [disabled]="busy()"
            [attr.aria-describedby]="action.primary && note() ? titleId + ' ' + noteId : titleId"
            (click)="acted.emit(action.id)"
          >
            {{ action.label }}
          </button>
        }
      </div>
      @if (note(); as said) {
        <p class="inbox-note small muted" [id]="noteId">{{ said }}</p>
      }
    }
    <ng-content />
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      padding-block: var(--space-4);
      border-block-end: 1px solid var(--color-divider);
    }
    :host(:last-child) {
      border-block-end: 0;
    }
    .inbox-title {
      margin: 0;
      font-weight: 700;
      overflow-wrap: anywhere;
    }
    .inbox-detail,
    .inbox-note {
      margin: 0;
      overflow-wrap: anywhere;
    }
  `,
})
export class InboxItemComponent {
  readonly title = input.required<string>();
  readonly detail = input<string | null>(null);
  /** What the primary answer moves, in one line under the answers; read with that answer. */
  readonly note = input<string | null>(null);
  /** At most two are shown. */
  readonly actions = input<readonly InboxAction[]>([]);
  readonly canAnswer = input(false);
  readonly busy = input(false);

  readonly acted = output<string>();

  protected readonly titleId = `inbox-item-${nextId++}`;
  protected readonly noteId = `${this.titleId}-note`;
}
