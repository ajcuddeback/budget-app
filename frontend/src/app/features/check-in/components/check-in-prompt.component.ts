import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../../../core/auth.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { IconComponent } from '../../../shared/components/icon.component';
import { Week } from '../data/check-in.models';
import { CheckInService } from '../data/check-in.service';
import { Said } from '../data/check-in-text';
import { StatementNamesService } from '../../bills/data/statement-names';

/**
 * Home's check-in line (`dashboard.md`, *Full-width lines*): *"Weekly check-in · due Sunday"*,
 * then *"3 charges waiting on a category."* and **Start now**.
 *
 * **A convenience, never a gate.** It asks for the week containing the server's today; a refusal
 * of any kind (no household, a network failure) simply shows nothing, and the cards around it are
 * untouched. Hidden on a completed week, unless something still needs you: Home's one count of the
 * one Needs you list (bank questions and bill questions, #163). A `VIEWER` may read a check-in but
 * not start one, so the button says **Open**.
 */
@Component({
  selector: 'app-check-in-prompt',
  imports: [IconComponent, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (shown(); as week) {
      <aside class="check-in-line" [attr.aria-label]="'checkIn.prompt.label' | t">
        <span class="icon"><app-icon name="check-cal" /></span>
        <div class="text">
          <p class="title">
            {{
              (week.status === 'COMPLETED' ? 'home.checkIn.titleDone' : 'home.checkIn.title') | t
            }}
          </p>
          <p class="small">{{ waiting().key | t: waiting().params }}</p>
        </div>
        <a class="btn btn-primary btn-small" routerLink="/check-in">{{ action() | t }}</a>
      </aside>
    }
  `,
  styles: `
    .check-in-line {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-3);
      padding: var(--space-3) var(--space-4);
      border-radius: var(--radius-lg);
      background: var(--brand-softer);
    }
    .icon {
      display: inline-grid;
      place-items: center;
      inline-size: var(--avatar-sm);
      block-size: var(--avatar-sm);
      border-radius: var(--radius-sm);
      background: var(--surface);
      color: var(--brand);
    }
    .text {
      flex: 1 1 12rem;
    }
    .text p {
      margin: 0;
    }
    .title {
      font-weight: var(--weight-bold);
    }
    .small {
      color: var(--ink-2);
    }
  `,
})
export class CheckInPromptComponent {
  private readonly service = inject(CheckInService);
  private readonly auth = inject(AuthService);
  private readonly statementNames = inject(StatementNamesService);
  private readonly week = signal<Week | null>(null);
  /** Bill questions (#163); none from a server without them. */
  private readonly billAsks = signal(0);

  protected readonly action = computed<MessageKey>(() =>
    this.auth.membership()?.role === 'VIEWER' || this.week()?.status === 'COMPLETED'
      ? 'checkIn.prompt.open'
      : this.week()?.status === 'DRAFT'
        ? 'checkIn.prompt.continue'
        : 'checkIn.prompt.start',
  );

  protected readonly shown = computed(() => {
    const week = this.week();
    return week && (week.status !== 'COMPLETED' || this.needsYou() > 0) ? week : null;
  });

  /** Open bank and bill questions: the Needs you list's count. */
  private readonly needsYou = computed(
    () =>
      (this.week()?.steps.find((candidate) => candidate.step === 'WHATS_NEW')?.bankQuestions ?? 0) +
      this.billAsks(),
  );

  /** Rows still wanting a category and open bank questions: the server's counts. */
  protected readonly waiting = computed<Said>(() => {
    const steps = this.week()?.steps ?? [];
    const step = steps.find((candidate) => candidate.step === 'CATEGORIZE');
    const uncategorised = step ? Math.max(0, step.questions - step.answeredCount) : 0;
    const fromBank = this.needsYou();
    const count = (this.week()?.status === 'COMPLETED' ? 0 : uncategorised) + fromBank;
    if (count === 0) {
      return { key: 'checkIn.prompt.quiet' };
    }
    // With a bank question among them they are not all waiting on a category.
    if (fromBank > 0) {
      return { key: 'bank.prompt.waiting', params: { count } };
    }
    return count === 1
      ? { key: 'checkIn.prompt.waitingOne' }
      : { key: 'checkIn.prompt.waiting', params: { count } };
  });

  constructor() {
    void this.load();
  }

  private async load(): Promise<void> {
    void this.loadBillAsks();
    try {
      this.week.set(await firstValueFrom(this.service.current()));
    } catch {
      this.week.set(null);
    }
  }

  private async loadBillAsks(): Promise<void> {
    try {
      const inbox = await firstValueFrom(this.statementNames.inbox());
      // The card payments asked about (#172) wait in the same Needs you.
      this.billAsks.set(inbox.asksTotal + (inbox.cardExtras?.length ?? 0));
    } catch {
      this.billAsks.set(0);
    }
  }
}
