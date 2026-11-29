import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { GoalProgressComponent } from '../../../shared/components/goal-progress.component';
import { GoalPage } from '../../goals/data/goal.models';

const MOST = 3;

/**
 * Up to three open goals, the ones not yet reached first, otherwise in the server's order (soonest
 * target month). Each is the shared goal row and opens its own goal.
 */
@Component({
  selector: 'app-goals-card',
  imports: [GoalProgressComponent, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (shown().length === 0) {
      <p class="card-note">{{ 'home.goals.empty' | t }}</p>
    } @else {
      <ul class="rows">
        @for (goal of shown(); track goal.id) {
          <li class="row">
            <a class="goal-link" [routerLink]="['/goals', goal.id]">
              <app-goal-progress
                [name]="goal.name"
                [targetMonth]="goal.targetMonth"
                [saved]="goal.saved"
                [target]="goal.targetAmount"
                [currency]="goal.currency"
              />
            </a>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    .row {
      padding-block: var(--space-3);
    }

    .goal-link {
      display: block;
      flex: 1 1 100%;
      color: inherit;
      text-decoration: none;
    }

    .goal-link:hover {
      text-decoration: underline;
    }
  `,
})
export class GoalsCardComponent {
  readonly page = input.required<GoalPage>();

  protected readonly shown = computed(() => {
    const open = this.page().content.filter((goal) => !goal.archived);
    return [...open.filter((goal) => !goal.reached), ...open.filter((goal) => goal.reached)].slice(
      0,
      MOST,
    );
  });
}
