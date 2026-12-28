import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BankStatus } from '../../features/bank/data/bank.models';
import { NO_PAIRS } from '../../features/bank/data/bank-pairs.models';
import { NeedsYouSummary } from '../../features/needs-you/data/needs-you.service';
import {
  CURRENT,
  GYM,
  NOT_YET_KEY,
  NOW,
  billsPage,
  inbox,
  pageOf,
  setupWith,
} from '../../features/needs-you/testing/needs-you-fixtures';
import { Routes, refuse, serve } from '../../testing/serve';
import { ShellState } from './shell-state.service';

/**
 * The *Needs you* badge in the shell (`bank-connections.md`, *Needs you summary*): the server's
 * counts kind by kind, plus kind 5 worked out on this device, and the 0.8 reads on a server a
 * release behind.
 */

const STATUS: BankStatus = {
  configured: true,
  acknowledged: true,
  acknowledgementVersion: 1,
  needsYou: 1,
};

function summary(over: Partial<NeedsYouSummary> = {}): NeedsYouSummary {
  return {
    billAsks: 1,
    cardExtraAsks: 1,
    cardPaymentAsks: 0,
    claimAsks: 0,
    heldAsks: 1,
    sameOne: 1,
    pairQuestions: 1,
    paidFromOutside: 1,
    billSuggestions: 2,
    uncategorised: 14,
    total: 9,
    ...over,
  };
}

function routes(over: Routes = {}): Routes {
  return {
    '/api/bank-connections/status': STATUS,
    '/api/needs-you/summary': summary(),
    '/api/bills': billsPage([GYM]),
    '/api/accounts': pageOf([CURRENT]),
    ...over,
  };
}

async function counted(reads: Routes) {
  const { http } = setupWith(null);
  const shell = TestBed.inject(ShellState);
  const refreshing = shell.refreshCount();
  const answered = await serve(null, http, reads);
  await refreshing;
  return { shell, answered };
}

describe('ShellState, the Needs you badge', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(NOW);
  });

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
  });

  it("is the summary's total plus the bills kept by hand, with the device's date", async () => {
    const { shell, answered } = await counted(routes());

    // Nine from the server (the rows with no category count once), and Gym, due on the 22nd.
    expect(shell.needsYou()).toBe(10);
    expect(answered).toContain('/api/needs-you/summary?today=2026-11-20');
    // The summary stands in for the 0.8 reads of the bank pairs and the bill questions.
    expect(answered.some((url) => url.startsWith('/api/bank-pairs'))).toBe(false);
    expect(answered.some((url) => url.startsWith('/api/bill-matches'))).toBe(false);
  });

  it('leaves out a bill kept by hand that Not yet hid today, on this device', async () => {
    localStorage.setItem(NOT_YET_KEY, JSON.stringify({ 'gym:2026-11-22': '2026-11-20' }));

    const { shell } = await counted(routes());

    expect(shell.needsYou()).toBe(9);
  });

  it('counts no kept bills when their reads fail, and keeps the rest', async () => {
    const { shell } = await counted(routes({ '/api/bills': refuse(500) }));

    expect(shell.needsYou()).toBe(9);
  });

  it('adds up the 0.8 reads on a server with no summary', async () => {
    const { shell, answered } = await counted(
      routes({
        '/api/needs-you/summary': refuse(404, 'request-rejected'),
        '/api/bank-pairs': NO_PAIRS,
        '/api/bill-matches': inbox({ asksTotal: 2 }),
      }),
    );

    // One Same one? from the status, two bill questions, and Gym.
    expect(shell.needsYou()).toBe(4);
    expect(answered.some((url) => url.startsWith('/api/bank-pairs'))).toBe(true);
  });

  it("follows what Needs you's stores report after an answer, with no read of its own", async () => {
    const { shell } = await counted(routes());

    shell.reportKept(0);
    shell.reportBillQuestions(0);

    expect(shell.needsYou()).toBe(6);
  });

  it('shows nothing of the last household once signed out', async () => {
    const { shell } = await counted(routes());

    shell.clear();

    expect(shell.needsYou()).toBe(0);
  });
});
