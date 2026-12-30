import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';

/** Where one card's read has got to. Each card has its own, so one failure stays in its card. */
export type CardState = 'loading' | 'failed' | 'ready';

/**
 * One Home card: a heading that opens the card's own page, and the card's read state.
 *
 * Presentational. The content is projected and only shown once the read has landed; a failed
 * read says so in this card alone, with **Try again**, and every other card is untouched.
 */
@Component({
  selector: 'app-home-card',
  imports: [RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card home-card" [attr.aria-labelledby]="headingId()">
      <div class="home-card-head">
        <h2 class="card-title" [id]="headingId()">
          <a class="home-card-link" [routerLink]="link()">{{ heading() | t }}</a>
        </h2>
        <ng-content select="[card-aside]" />
      </div>
      @switch (state()) {
        @case ('loading') {
          <div class="shape" role="status" [attr.aria-label]="'common.loading' | t"></div>
        }
        @case ('failed') {
          <div class="cluster" role="alert">
            <p class="failed">{{ 'home.failed' | t }}</p>
            <button type="button" class="btn btn-secondary btn-small" (click)="retry.emit()">
              {{ 'common.retry' | t }}
            </button>
          </div>
        }
        @default {
          <ng-content />
        }
      }
    </section>
  `,
  styles: `
    /* In a band of cards (Home's layout), the card fills its place, so a band's cards end together. */
    .home-card {
      flex: 1;
      min-inline-size: 0;
    }
    .home-card-head {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      justify-content: space-between;
      gap: var(--space-2);
    }
    .home-card-link {
      color: inherit;
      text-decoration: none;
    }

    .home-card-link:hover {
      text-decoration: underline;
    }

    .failed {
      margin: 0;
    }
    .shape {
      block-size: calc(var(--touch-lg) * 2);
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
    }
  `,
})
export class HomeCardComponent {
  readonly heading = input.required<MessageKey>();
  readonly headingId = input.required<string>();
  readonly link = input.required<string>();
  readonly state = input.required<CardState>();
  readonly retry = output();
}
