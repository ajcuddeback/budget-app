import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ChipComponent } from '../../../shared/components/chip.component';
import { IconComponent } from '../../../shared/components/icon.component';

/** Which of the three set-up steps are done, each from its own read being non-empty. */
export interface SetupSteps {
  accounts: boolean;
  plan: boolean;
  envelopes: boolean;
}

export function stepsDone(steps: SetupSteps): number {
  return [steps.accounts, steps.plan, steps.envelopes].filter(Boolean).length;
}

interface Step {
  number: number;
  done: boolean;
  title: MessageKey;
  detail: MessageKey;
  links: readonly { label: MessageKey; to: string; query?: Record<string, string> }[];
  note?: MessageKey;
}

/**
 * First run (`dashboard.md`, *States*): the household has no account yet, so the welcome replaces
 * Home's cards. Three steps, each ticked once its read is non-empty. A `VIEWER` is told it is
 * being set up and offered nothing to do.
 */
@Component({
  selector: 'app-home-welcome',
  imports: [ChipComponent, IconComponent, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card welcome" aria-labelledby="home-welcome">
      <h1 class="page-title" id="home-welcome">{{ 'home.welcome.title' | t: { name: name() } }}</h1>
      @if (canWrite()) {
        <p class="lede">{{ 'home.welcome.lede' | t }}</p>
        <p class="muted">{{ 'home.welcome.hint' | t }}</p>
      } @else {
        <p class="lede">{{ 'home.welcome.viewer' | t }}</p>
      }
    </section>
    @if (canWrite()) {
      <ol class="steps">
        @for (step of list(); track step.number) {
          <li class="card step" [class.done]="step.done">
            <span class="number" aria-hidden="true">
              @if (step.done) {
                <app-icon name="check" />
              } @else {
                {{ step.number }}
              }
            </span>
            <div class="step-body">
              <h2 class="card-title">{{ step.title | t }}</h2>
              <p class="muted">{{ step.detail | t }}</p>
              @if (step.done) {
                <app-chip class="lead" tone="positive" icon="check">{{
                  'home.welcome.stepDone' | t
                }}</app-chip>
              } @else {
                <div class="cluster">
                  @for (link of step.links; track link.label; let first = $first) {
                    <a
                      class="btn btn-small"
                      [class.btn-primary]="first"
                      [class.btn-secondary]="!first"
                      [routerLink]="link.to"
                      [queryParams]="link.query ?? null"
                    >
                      {{ link.label | t }}
                    </a>
                  }
                </div>
              }
              @if (step.note; as note) {
                <p class="small muted">{{ note | t }}</p>
              }
            </div>
          </li>
        }
      </ol>
    }
    <div class="private">
      <app-icon class="lock" name="lock" />
      <div>
        <p>{{ 'home.welcome.private' | t }}</p>
        <p class="small muted">{{ 'home.welcome.privateDetail' | t }}</p>
      </div>
    </div>
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-5);
    }
    p,
    h1,
    h2 {
      margin: 0;
    }
    .welcome {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
    }
    .lede {
      font-size: var(--text-body-lg);
    }
    .steps {
      display: grid;
      gap: var(--space-4);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    @media (min-width: 64rem) {
      .steps {
        grid-template-columns: repeat(3, minmax(0, 1fr));
      }
    }
    .step {
      display: flex;
      gap: var(--space-4);
    }
    .step-body {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
    }
    .number {
      display: inline-grid;
      place-items: center;
      flex: none;
      inline-size: var(--avatar-sm);
      block-size: var(--avatar-sm);
      border-radius: var(--radius-pill);
      background: var(--brand-softer);
      color: var(--brand);
      font-weight: var(--weight-bold);
    }
    .done .number {
      background: var(--positive-soft);
      color: var(--positive);
    }
    .lead {
      align-self: flex-start;
    }
    .lock {
      flex: none;
      color: var(--brand);
    }
    .private {
      display: flex;
      gap: var(--space-3);
      color: var(--ink-2);
    }
  `,
})
export class HomeWelcomeComponent {
  /** The first word of the display name. */
  readonly name = input('');
  readonly canWrite = input(false);
  readonly steps = input.required<SetupSteps>();
  /** Offer **Link a bank** only where bank connections are in use. */
  readonly banks = input(false);

  protected readonly list = computed<Step[]>(() => {
    const steps = this.steps();
    return [
      {
        number: 1,
        done: steps.accounts,
        title: 'home.welcome.accountsTitle',
        detail: 'home.welcome.accountsDetail',
        links: [
          { label: 'home.welcome.addAccount', to: '/accounts' },
          ...(this.banks()
            ? [{ label: 'home.welcome.linkBank' as MessageKey, to: '/bank-connections' }]
            : []),
        ],
        note: 'home.welcome.accountsNote',
      },
      {
        number: 2,
        done: steps.plan,
        title: 'home.welcome.planTitle',
        detail: 'home.welcome.planDetail',
        links: [
          { label: 'home.welcome.addPaycheck', to: '/bills' },
          { label: 'home.welcome.addBill', to: '/bills' },
        ],
      },
      {
        number: 3,
        done: steps.envelopes,
        title: 'home.welcome.envelopeTitle',
        detail: 'home.welcome.envelopeDetail',
        links: [{ label: 'home.welcome.addEnvelope', to: '/budget', query: { add: 'this-month' } }],
      },
    ];
  });
}
