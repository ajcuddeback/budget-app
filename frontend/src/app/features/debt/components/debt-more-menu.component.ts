import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OutputEmitterRef,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import { TranslatePipe } from '../../../core/i18n/t.pipe';

/**
 * A debt's **More** menu: the quiet, rarer actions, kept out of the row's buttons. **Remove from
 * plan** (archive) on every debt, and **Follow the linked card** where a hand-kept card debt may
 * follow one (ADR-0092). A disclosure, as the Accounts rows' *More actions* is: no focus trap, and
 * choosing an item closes it and returns focus to its button.
 */
@Component({
  selector: 'app-debt-more-menu',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(document:keydown.escape)': 'close(true)', '(document:click)': 'outside($event)' },
  template: `
    <details class="debt-menu" #menu>
      <summary class="btn btn-ghost btn-small">
        {{ 'debt.more' | t }}
        <span class="visually-hidden">{{ name() }}</span>
      </summary>
      <ul class="debt-menu-list">
        @if (canFollow()) {
          <li>
            <button
              type="button"
              class="debt-menu-item"
              [disabled]="busy()"
              (click)="choose(follow)"
            >
              {{ 'debt.follow.action' | t }}
              <span class="visually-hidden">{{ name() }}</span>
            </button>
          </li>
        }
        <li>
          <button type="button" class="debt-menu-item" [disabled]="busy()" (click)="choose(remove)">
            {{ 'debt.archive.remove' | t }}
            <span class="visually-hidden">{{ name() }}</span>
          </button>
        </li>
      </ul>
    </details>
  `,
  styles: `
    :host {
      display: inline-block;
    }
    .debt-menu {
      position: relative;
    }
    .debt-menu > summary {
      list-style: none;
    }
    .debt-menu > summary::-webkit-details-marker {
      display: none;
    }
    .debt-menu-list {
      position: absolute;
      inset-inline-end: 0;
      inset-block-start: 100%;
      z-index: 10;
      min-inline-size: 13rem;
      margin: var(--space-1) 0 0;
      padding: var(--space-2);
      list-style: none;
      background: var(--surface-raised);
      border: 1px solid var(--line);
      border-radius: var(--radius-md);
      box-shadow: var(--shadow-3);
    }
    .debt-menu-item {
      display: block;
      inline-size: 100%;
      min-block-size: 2.75rem;
      padding: var(--space-2) var(--space-3);
      border: 0;
      border-radius: var(--radius-sm);
      background: transparent;
      color: var(--ink);
      font: inherit;
      text-align: start;
      cursor: pointer;
    }
    .debt-menu-item:hover:not(:disabled) {
      background: color-mix(in srgb, var(--ink) 7%, transparent);
    }
    .debt-menu-item:disabled {
      opacity: 0.45;
      cursor: not-allowed;
    }
  `,
})
export class DebtMoreMenuComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly menu = viewChild.required<ElementRef<HTMLDetailsElement>>('menu');

  /** The debt's name, read after each item's words by a screen reader. */
  readonly name = input.required<string>();
  readonly canFollow = input(false);
  readonly busy = input(false);

  readonly remove = output<void>();
  readonly follow = output<void>();

  protected choose(request: OutputEmitterRef<void>): void {
    this.close(true);
    request.emit();
  }

  protected close(refocus: boolean): void {
    const menu = this.menu().nativeElement;
    if (!menu.open) {
      return;
    }
    menu.open = false;
    if (refocus) {
      menu.querySelector('summary')?.focus();
    }
  }

  protected outside(event: Event): void {
    if (!this.host.nativeElement.contains(event.target as Node)) {
      this.close(false);
    }
  }
}
