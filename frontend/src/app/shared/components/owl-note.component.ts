import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IconComponent } from './icon.component';

export type OwlMood = 'calm' | 'happy' | 'sleepy' | 'wink';

/** `accent` for something to act on (the owl's fix); `brand` for a quiet pointer. */
export type OwlNoteTone = 'accent' | 'brand';

/**
 * The owl's one moment on a screen (never more than one): the owl, a title, an optional line, and
 * any buttons projected after them. *"Eating Out went $11.20 over."* · *"Raising the plan moves no
 * money. Still free stays the same."* · **Raise to $41.20** **Leave it**.
 */
@Component({
  selector: 'app-owl-note',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[attr.data-tone]': 'tone()' },
  template: `
    <app-icon class="owl" [name]="owl()" />
    <div class="body">
      <p class="title" dir="auto">{{ title() }}</p>
      @if (text(); as line) {
        <p class="text" dir="auto">{{ line }}</p>
      }
      <div class="actions"><ng-content /></div>
    </div>
  `,
  styles: `
    :host {
      display: flex;
      align-items: flex-start;
      gap: var(--space-3);
      padding: var(--space-4);
      border-radius: var(--radius-lg);
      background: var(--accent-soft);
      color: var(--ink);
    }
    :host([data-tone='brand']) {
      background: var(--brand-softer);
    }
    .owl {
      font-size: var(--owl-sm);
    }
    .body {
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: var(--space-1);
      min-inline-size: 0;
    }
    p {
      margin: 0;
      overflow-wrap: anywhere;
    }
    .title {
      font-weight: var(--weight-bold);
    }
    .text {
      color: var(--ink-2);
      font-size: var(--text-small);
    }
    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }
    .actions:empty {
      display: none;
    }
    .actions:not(:empty) {
      margin-block-start: var(--space-2);
    }
  `,
})
export class OwlNoteComponent {
  readonly title = input.required<string>();
  readonly text = input<string | null>(null);
  readonly mood = input<OwlMood>('calm');
  readonly tone = input<OwlNoteTone>('accent');

  protected readonly owl = computed(() => `owl-${this.mood()}` as const);
}
