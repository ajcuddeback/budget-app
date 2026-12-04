import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * What a card payment did, in the person's words: the money, then the debt plan and the bill. One
 * sentence a line, in one status region, so a screen reader reads it once, in order.
 */
@Component({
  selector: 'app-card-payment-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (lines().length > 0) {
      <div class="alert alert-success" role="status">
        @for (line of lines(); track $index) {
          <p>{{ line }}</p>
        }
      </div>
    }
  `,
})
export class CardPaymentNoticeComponent {
  readonly lines = input<readonly string[]>([]);
}
