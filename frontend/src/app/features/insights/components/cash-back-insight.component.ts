import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { CashBackReport } from '../../accounts/data/cash-back.models';
import { CashBackService } from '../../accounts/data/cash-back.service';

/**
 * Cash back earned this year and last, in total and per card (#148). Money in, not less spending,
 * so it sits beside the reports rather than inside them. Nothing at all while it loads, when no
 * card has any, or on a server a release behind.
 */
@Component({
  selector: 'app-cash-back-insight',
  imports: [TranslatePipe, MoneyPipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (report(); as figures) {
      @if (figures.cards.length > 0) {
        <section class="card insights-card stack" aria-labelledby="insights-cash-back-heading">
          <h2 class="label" id="insights-cash-back-heading">
            {{ 'insights.cashBack.heading' | t }}
          </h2>
          <p class="small muted">{{ 'insights.cashBack.lede' | t }}</p>
          @for (total of figures.totals; track total.currency) {
            <dl class="totals">
              <div>
                <dt class="small muted">
                  {{ 'insights.cashBack.earnedIn' | t: { year: figures.year } }}
                </dt>
                <dd class="total amount">{{ total.thisYear | money: total.currency }}</dd>
              </div>
              <div>
                <dt class="small muted">
                  {{ 'insights.cashBack.earnedIn' | t: { year: figures.year - 1 } }}
                </dt>
                <dd class="total amount">{{ total.lastYear | money: total.currency }}</dd>
              </div>
            </dl>
          }
          <ul class="rows" [attr.aria-label]="'insights.cashBack.cards' | t">
            @for (card of figures.cards; track card.accountId) {
              <li class="row">
                <div class="row-main">
                  <a
                    class="link row-title"
                    dir="auto"
                    [routerLink]="['/accounts', card.accountId, 'card']"
                    >{{ card.name }}</a
                  >
                  <span class="row-sub">{{
                    'insights.cashBack.lastYearOf'
                      | t
                        : { amount: (card.lastYear | money: card.currency), year: figures.year - 1 }
                  }}</span>
                </div>
                <span class="amount">{{ card.thisYear | money: card.currency }}</span>
              </li>
            }
          </ul>
        </section>
      }
    }
  `,
  styles: `
    :host {
      display: contents;
    }
    .totals {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--space-4);
      margin: 0;
    }
    .totals dd {
      margin: 0;
    }
    .total {
      font-size: 1.5rem;
      font-weight: 700;
    }
  `,
})
export class CashBackInsightComponent implements OnInit {
  private readonly service = inject(CashBackService);

  protected readonly report = signal<CashBackReport | null>(null);

  ngOnInit(): void {
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.report.set(await firstValueFrom(this.service.report()));
    } catch {
      // A convenience beside the reports: failing to read it never fails the page.
      this.report.set(null);
    }
  }
}
