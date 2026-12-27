import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IconComponent } from './icon.component';
import { OwlMood } from './owl-note.component';

/**
 * The one big card at the top of a place (Home, Budget, Debt plan, Net worth): `--radius-xl`,
 * card shadow and ring, generous padding, and the owl at its lower right from tablet width up.
 * Its content is the page's own: the sentence, its lines and figures.
 */
@Component({
  selector: 'app-hero',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="content"><ng-content /></div>
    @if (owlIcon(); as icon) {
      <app-icon class="owl" [name]="icon" />
    }
  `,
  styles: `
    :host {
      display: flex;
      align-items: flex-end;
      gap: var(--space-6);
      padding: var(--space-5);
      border-radius: var(--radius-xl);
      background: var(--surface);
      box-shadow: var(--shadow-2), var(--ring-card);
    }
    .content {
      flex: 1;
      min-inline-size: 0;
    }
    .owl {
      display: none;
      font-size: var(--owl-lg);
    }
    @media (min-width: 48rem) {
      :host {
        padding: var(--space-8);
      }
      .owl {
        display: inline-block;
      }
    }
  `,
})
export class HeroComponent {
  /** The owl in a mood, or null for none. */
  readonly owl = input<OwlMood | null>('calm');

  protected readonly owlIcon = computed(() => {
    const mood = this.owl();
    return mood ? (`owl-${mood}` as const) : null;
  });
}
