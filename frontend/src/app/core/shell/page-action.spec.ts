import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { pageAction } from './page-action';

@Component({ template: '' })
class Asking {
  readonly asked = pageAction();
}

describe('pageAction', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: '**', component: Asking }])],
    });
  });

  it('reads ?do= and drops it from the address, keeping the rest', async () => {
    const harness = await RouterTestingHarness.create();
    const page = await harness.navigateByUrl('/transactions?do=add&accountId=a1', Asking);
    await harness.fixture.whenStable();

    expect(page.asked()).toBe('add');
    expect(TestBed.inject(Router).url).toBe('/transactions?accountId=a1');
  });

  it('hears a request made while the page is open', async () => {
    const harness = await RouterTestingHarness.create();
    const page = await harness.navigateByUrl('/transactions', Asking);
    expect(page.asked()).toBeNull();

    await harness.navigateByUrl('/transactions?do=pay-card');

    expect(page.asked()).toBe('pay-card');
  });

  it('ignores an action it does not know', async () => {
    const harness = await RouterTestingHarness.create();
    const page = await harness.navigateByUrl('/transactions?do=delete-everything', Asking);
    await harness.fixture.whenStable();

    expect(page.asked()).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/transactions');
  });
});
