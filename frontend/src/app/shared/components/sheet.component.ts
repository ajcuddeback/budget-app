import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { TranslatePipe } from '../../core/i18n/t.pipe';
import { IconComponent } from './icon.component';

/** Where the side panel replaces the bottom sheet: the desktop breakpoint (design/README.md). */
export const SHEET_PANEL_QUERY = '(min-width: 64rem)';

/**
 * A row's detail, or a short form, beside or over the page: from 64 rem a side panel in the
 * page's flow (`--panel-w`, sticky; the page lays it out beside its list), below that a modal
 * sheet rising from the bottom, up to 92 % of the height, over a scrim.
 *
 * The owner shows it with `@if` and removes it on [closed]: the close button, Escape, or a tap on
 * the scrim. It is a native `<dialog>`, named by [label]: as a sheet it is modal, so focus moves in
 * and the page behind is inert; as a panel it is not, so the list stays usable beside it. Focus
 * returns to whatever opened it when it goes, as `ModalDirective` explains.
 */
@Component({
  selector: 'app-sheet',
  imports: [IconComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[attr.data-mode]': 'panel() ? "panel" : "sheet"',
    '(click)': 'onClick($event)',
    '(keydown.escape)': 'onEscape()',
  },
  template: `
    <dialog #dialog [attr.aria-label]="label()" (close)="onClose()">
      <div class="frame">
        <div class="head">
          <span class="handle" aria-hidden="true"></span>
          <button
            type="button"
            class="close"
            [attr.aria-label]="'common.close' | t"
            (click)="closed.emit()"
          >
            <app-icon name="x" />
          </button>
        </div>
        <div class="body"><ng-content /></div>
      </div>
    </dialog>
  `,
  styles: `
    :host {
      display: contents;
    }
    dialog {
      box-sizing: border-box;
      padding: 0;
      border: 0;
      background: var(--surface);
      color: var(--ink);
      box-shadow: var(--shadow-3), var(--ring-card);
      overflow: auto;
      overscroll-behavior: contain;
    }
    dialog:modal {
      inset-block: auto 0;
      inline-size: 100%;
      max-inline-size: 100%;
      max-block-size: 92dvh;
      margin: 0;
      border-start-start-radius: var(--radius-xl);
      border-start-end-radius: var(--radius-xl);
      animation: rise var(--dur-slow) var(--ease-gentle);
    }
    dialog:modal::backdrop {
      background: var(--scrim);
    }
    dialog:not(:modal) {
      position: sticky;
      inset-block-start: var(--space-6);
      inline-size: var(--panel-w);
      max-block-size: calc(100dvh - 2 * var(--space-6));
      margin: 0;
      border-radius: var(--radius-xl);
    }
    .frame {
      padding: var(--space-2) var(--space-5) var(--space-6);
    }
    .head {
      display: flex;
      align-items: center;
      justify-content: flex-end;
      min-block-size: var(--touch);
    }
    .handle {
      position: absolute;
      inset-inline-start: 50%;
      inline-size: var(--space-10);
      block-size: var(--space-1);
      border-radius: var(--radius-pill);
      background: var(--line-strong);
      transform: translateX(-50%);
    }
    dialog:not(:modal) .handle {
      display: none;
    }
    .close {
      display: inline-grid;
      place-items: center;
      inline-size: var(--touch);
      block-size: var(--touch);
      padding: 0;
      border: 0;
      border-radius: var(--radius-pill);
      background: transparent;
      color: var(--ink-2);
      font-size: var(--text-body-lg);
      cursor: pointer;
    }
    .close:hover {
      background: var(--surface-sunk);
      color: var(--ink);
    }
    @keyframes rise {
      from {
        transform: translateY(100%);
      }
    }
  `,
})
export class SheetComponent {
  /** The dialog's accessible name: what it is about, *"Greenfield Market"*. */
  readonly label = input.required<string>();
  /** The person asked to close it. */
  readonly closed = output<void>();

  /** Showing as the side panel (wide) rather than the bottom sheet. */
  protected readonly panel = signal(false);

  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  private opener: HTMLElement | null = null;
  private destroyed = false;

  constructor() {
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      const element = this.dialog().nativeElement;
      const active = element.ownerDocument.activeElement;
      this.opener = active instanceof HTMLElement ? active : null;
      const wide = element.ownerDocument.defaultView?.matchMedia?.(SHEET_PANEL_QUERY) ?? null;
      this.open(wide?.matches ?? false);
      const change = (event: MediaQueryListEvent) => this.open(event.matches);
      wide?.addEventListener('change', change);
      destroyRef.onDestroy(() => {
        wide?.removeEventListener('change', change);
        this.destroyed = true;
        if (element.open) {
          element.close();
        }
        if (this.opener?.isConnected) {
          this.opener.focus();
        }
      });
    });
  }

  private open(asPanel: boolean): void {
    const element = this.dialog().nativeElement;
    this.panel.set(asPanel);
    if (element.open) {
      element.close();
    }
    if (typeof element.showModal !== 'function') {
      // A DOM without the dialog API (a test DOM) still gets an open dialog.
      element.setAttribute('open', '');
    } else if (asPanel) {
      element.show();
    } else {
      element.showModal();
    }
  }

  protected onClose(): void {
    // Escape on the modal sheet. A close of our own (a change of width) leaves it open again.
    if (!this.destroyed && !this.dialog().nativeElement.open) {
      this.closed.emit();
    }
  }

  protected onEscape(): void {
    // The modal sheet closes itself on Escape and says so through onClose; the panel does not.
    if (this.panel()) {
      this.closed.emit();
    }
  }

  protected onClick(event: MouseEvent): void {
    // The scrim belongs to the dialog element itself; its content sits inside the frame.
    if (!this.panel() && event.target === this.dialog().nativeElement) {
      this.closed.emit();
    }
  }
}
