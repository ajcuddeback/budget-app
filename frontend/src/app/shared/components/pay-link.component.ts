import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TranslatePipe } from '../../core/i18n/t.pipe';

/**
 * "Pay at autofin.com ↗": where a bill or a debt is paid (bills-and-income.md, "Where to pay").
 *
 * The address is the server's, already limited to https (or http at home). It is bound through
 * Angular's `[href]`, which sanitises it again, and only an `http:` or `https:` address is rendered
 * at all — never `innerHTML`, never `bypassSecurityTrust`. It opens in a new tab with no opener and
 * no referrer. The visible text is the host, never the address.
 */
@Component({
  selector: 'app-pay-link',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (safeUrl(); as url) {
      <a class="link pay-link" [href]="url" target="_blank" rel="noopener noreferrer">
        {{ 'bills.payAt' | t: { host: host() ?? '' } }}
        <span class="visually-hidden">{{ 'bills.payAtNewTab' | t }}</span>
      </a>
    }
  `,
})
export class PayLinkComponent {
  readonly url = input<string | null | undefined>(null);
  readonly host = input<string | null | undefined>(null);

  protected readonly safeUrl = computed(() => {
    const url = this.url();
    if (!url || !this.host()) {
      return null;
    }
    try {
      const parsed = new URL(url);
      return parsed.protocol === 'https:' || parsed.protocol === 'http:' ? parsed.href : null;
    } catch {
      return null;
    }
  });
}
