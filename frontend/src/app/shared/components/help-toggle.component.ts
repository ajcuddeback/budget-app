import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';
import { MessageKey, MessageParams } from '../../core/i18n/messages';
import { TranslatePipe } from '../../core/i18n/t.pipe';

let nextId = 0;

/**
 * The ⓘ "How is this worked out?" toggle (design/README.md, "Copy").
 *
 * A long explanation never sits on the page: the page keeps a short phrase and this button opens
 * the rest. The explanation's message key ends in `.help`, which is what `tools/copy-check.sh`
 * uses to tell it from on-page copy.
 *
 * Disclosure pattern: a real `<button>` with `aria-expanded` and `aria-controls` pointing at the
 * region it opens. The region stays in the DOM and is `hidden` while closed, so the reference
 * never dangles. Space and Enter work because it is a button; the focus ring is the global one.
 *
 * Presentational: inputs in, nothing injected. The text is a message key, so it is translated
 * like everything else.
 */
@Component({
  selector: 'app-help-toggle',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      type="button"
      class="help-button"
      [attr.aria-expanded]="open()"
      [attr.aria-controls]="regionId"
      (click)="open.set(!open())"
    >
      <span aria-hidden="true">ⓘ</span>
      <span class="visually-hidden">{{ label() | t }}</span>
    </button>
    <span class="help-region" role="note" [id]="regionId" [hidden]="!open()">
      {{ key() | t: params() }}
    </span>
  `,
  styles: `
    :host {
      display: inline;
    }
    .help-button {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-inline-size: 1.75rem;
      min-block-size: 1.75rem;
      padding: 0;
      border: 0;
      border-radius: var(--radius-sm);
      background: transparent;
      color: var(--color-accent-text);
      font: inherit;
      line-height: 1;
      cursor: pointer;
    }
    .help-button:hover {
      color: var(--color-accent-text-hover);
    }
    .help-button[aria-expanded='true'] {
      background: var(--color-surface);
    }
    .help-region {
      display: block;
      margin-block: var(--space-2);
      padding-inline-start: var(--space-3);
      border-inline-start: 2px solid var(--color-divider);
      color: var(--color-muted);
      font-size: 0.875rem;
      max-inline-size: 60ch;
    }
    .help-region[hidden] {
      display: none;
    }
  `,
})
export class HelpToggleComponent {
  /** The explanation: a message whose key ends in `.help`. */
  readonly key = input.required<MessageKey>();
  readonly params = input<MessageParams>({});
  /** The button's accessible name. */
  readonly label = input<MessageKey>('common.helpToggle');

  protected readonly open = signal(false);
  protected readonly regionId = `help-region-${nextId++}`;
}
