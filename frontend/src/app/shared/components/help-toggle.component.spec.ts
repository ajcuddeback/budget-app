import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../core/i18n/i18n.service';
import { HelpToggleComponent } from './help-toggle.component';

async function render(): Promise<ComponentFixture<HelpToggleComponent>> {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(HelpToggleComponent);
  fixture.componentRef.setInput('key', 'debt.history.help');
  fixture.detectChanges();
  return fixture;
}

describe('HelpToggleComponent', () => {
  it('is a button named "How is this worked out?" that starts closed', async () => {
    const root = (await render()).nativeElement as HTMLElement;
    const button = root.querySelector('button')!;

    expect(button.type).toBe('button');
    expect(button.textContent).toContain('How is this worked out?');
    expect(button.getAttribute('aria-expanded')).toBe('false');
    expect(root.querySelector<HTMLElement>('[role=note]')!.hidden).toBe(true);
  });

  it('controls a region that exists while it is closed', async () => {
    const root = (await render()).nativeElement as HTMLElement;
    const button = root.querySelector('button')!;
    const region = root.querySelector<HTMLElement>('[role=note]')!;

    expect(region.id).not.toBe('');
    expect(button.getAttribute('aria-controls')).toBe(region.id);
  });

  it('opens and closes the explanation with the button, which Enter and Space press', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    const button = root.querySelector('button')!;
    const region = root.querySelector<HTMLElement>('[role=note]')!;

    button.click();
    fixture.detectChanges();
    expect(button.getAttribute('aria-expanded')).toBe('true');
    expect(region.hidden).toBe(false);
    expect(region.textContent).toContain('Interest is the balance times the annual rate');

    button.click();
    fixture.detectChanges();
    expect(button.getAttribute('aria-expanded')).toBe('false');
    expect(region.hidden).toBe(true);
  });
});
