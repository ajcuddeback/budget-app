import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { AuthService } from './auth.service';
import { LastAccountService } from './last-account.service';

describe('LastAccountService', () => {
  const user = signal<{ id: string } | null>({ id: 'ada' });
  let remembered: LastAccountService;

  beforeEach(() => {
    localStorage.clear();
    user.set({ id: 'ada' });
    TestBed.configureTestingModule({
      providers: [{ provide: AuthService, useValue: { user } }],
    });
    remembered = TestBed.inject(LastAccountService);
  });

  it('remembers each kind of action separately', () => {
    remembered.remember('envelope-entry', 'acc-1');
    remembered.remember('bill-payment', 'acc-2');

    expect(remembered.get('envelope-entry')).toBe('acc-1');
    expect(remembered.get('bill-payment')).toBe('acc-2');
    expect(remembered.get('transaction')).toBeNull();
  });

  it("is one person's habit, never another member's default on the same device", () => {
    remembered.remember('envelope-entry', 'acc-1');

    user.set({ id: 'grace' });

    expect(remembered.get('envelope-entry')).toBeNull();
  });

  it('remembers "not from an account" as a choice of its own', () => {
    remembered.remember('envelope-entry', '');

    expect(remembered.get('envelope-entry')).toBe('');
  });

  it('offers a remembered account only while it can still be chosen', () => {
    remembered.remember('bill-payment', 'acc-archived');

    expect(remembered.pick('bill-payment', [{ id: 'acc-1' }])).toBe('');
    expect(remembered.pick('bill-payment', [{ id: 'acc-archived' }])).toBe('acc-archived');
  });

  it('remembers nothing for nobody', () => {
    user.set(null);
    remembered.remember('transaction', 'acc-1');

    expect(remembered.get('transaction')).toBeNull();
    expect(localStorage.length).toBe(0);
  });
});
