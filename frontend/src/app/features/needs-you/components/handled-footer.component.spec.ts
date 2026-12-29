import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { settle } from '../../../testing/helpers';
import { NOW } from '../testing/needs-you-fixtures';
import { HandledFooterComponent } from './handled-footer.component';

/** "Everything else is handled." and the bank's last and next check, in the device's own time. */

/** An instant at this local time on the device: the footer shows it in the reader's zone. */
const local = (day: number, hours: number, minutes = 0) =>
  new Date(2026, 10, day, hours, minutes).toISOString();

async function render(inputs: Record<string, unknown>): Promise<ComponentFixture<unknown>> {
  TestBed.configureTestingModule({});
  const fixture = TestBed.createComponent(HandledFooterComponent);
  for (const [name, value] of Object.entries(inputs)) {
    fixture.componentRef.setInput(name, value);
  }
  await settle(fixture);
  return fixture;
}

const lines = (fixture: ComponentFixture<unknown>) =>
  Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('p')).map((p) =>
    p.textContent?.trim(),
  );

describe('HandledFooterComponent', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(NOW);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('says only that everything else is handled where banks are not in use', async () => {
    const fixture = await render({ lastCheck: null, nextCheck: null });

    expect(lines(fixture)).toEqual(['Everything else is handled.']);
  });

  it('says the banks were checked today at a time', async () => {
    const fixture = await render({ lastCheck: local(20, 6) });

    expect(lines(fixture)).toEqual([
      'Everything else is handled.',
      'Banks checked today at 6:00 AM.',
    ]);
  });

  it('names the day of a check made on another day', async () => {
    const fixture = await render({ lastCheck: local(18, 21, 30) });

    expect(lines(fixture)[1]).toBe('Banks checked Nov 18, 2026 at 9:30 PM.');
  });

  it('says when the next check is, once the server sends one', async () => {
    const fixture = await render({ lastCheck: local(20, 6), nextCheck: local(20, 12) });

    expect(lines(fixture)).toEqual([
      'Everything else is handled.',
      'Banks checked today at 6:00 AM.',
      'Next check around 12:00 PM.',
    ]);
  });

  it('says it in Home’s short form', async () => {
    const fixture = await render({
      lastCheck: local(18, 6),
      nextCheck: local(20, 12),
      short: true,
    });

    expect(lines(fixture)).toEqual([
      'Everything else is handled.',
      'Banks checked 6:00 AM',
      'Next check around 12:00 PM',
    ]);
  });
});
