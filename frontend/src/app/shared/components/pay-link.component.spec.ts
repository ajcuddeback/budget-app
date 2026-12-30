import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../core/i18n/i18n.service';
import { looksLikePayUrl } from '../../features/bills/data/bill-patch';
import { PayLinkComponent } from './pay-link.component';

async function render(url: string, host: string): Promise<HTMLElement> {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(PayLinkComponent);
  fixture.componentRef.setInput('url', url);
  fixture.componentRef.setInput('host', host);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

describe('PayLinkComponent', () => {
  it('shows the host, opening the address in a new tab with no opener and no referrer', async () => {
    const root = await render('https://www.autofin.com/pay', 'autofin.com');
    const link = root.querySelector('a');

    expect(link?.textContent).toContain('Pay at autofin.com ↗');
    expect(link?.getAttribute('href')).toBe('https://www.autofin.com/pay');
    expect(link?.getAttribute('target')).toBe('_blank');
    expect(link?.getAttribute('rel')).toBe('noopener noreferrer');
  });

  it('renders nothing at all for an address that is not http or https', async () => {
    for (const url of ['javascript:alert(1)', 'data:text/html,hi', 'file:///etc/passwd', 'nope']) {
      const root = await render(url, 'example.com');
      expect(root.querySelector('a')).toBeNull();
    }
  });
});

describe('looksLikePayUrl', () => {
  it('lets an empty field and an http(s) address through, and nothing else', () => {
    expect(looksLikePayUrl('')).toBe(true);
    expect(looksLikePayUrl('https://autofin.com/pay')).toBe(true);
    expect(looksLikePayUrl('javascript:alert(1)')).toBe(false);
    expect(looksLikePayUrl('autofin.com')).toBe(false);
  });
});
