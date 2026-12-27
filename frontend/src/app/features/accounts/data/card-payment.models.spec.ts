import { describe, expect, it } from 'vitest';
import { Account } from './account.models';
import {
  CardPaymentsResponse,
  NoticeTools,
  amountFor,
  effectLines,
  lumpSumNotice,
  lumpTotal,
  owedOn,
  paidFromChoices,
  payFromNotice,
  payableCards,
} from './card-payment.models';

function account(id: string, type: Account['type'], balance: string, extra: Partial<Account> = {}) {
  return {
    id,
    name: id,
    lastFour: null,
    type,
    currency: 'USD',
    openingBalance: '0',
    balance,
    archived: false,
    createdAt: '',
    updatedAt: '',
    version: 0,
    ...extra,
  } satisfies Account;
}

/** Words as `key|params`, so a test reads what was said without the English. */
const tools: NoticeTools = {
  t: (key, params) => (params ? `${key} ${JSON.stringify(params)}` : key),
  money: (amount, currency) => `${currency} ${amount}`,
};

describe('owedOn', () => {
  it('is the balance the other way up, as the string it came as', () => {
    expect(owedOn({ balance: '-1725.5000' })).toBe('1725.5');
    expect(owedOn({ balance: '-0.1000' })).toBe('0.1');
  });

  it('is zero for a card in credit or square', () => {
    expect(owedOn({ balance: '25.0000' })).toBe('0');
    expect(owedOn({ balance: '0.0000' })).toBe('0');
    expect(owedOn({ balance: '-0.0000' })).toBe('0');
  });
});

describe('payableCards', () => {
  it('lists open cards only, those that owe first and the one owing most at the top', () => {
    const list = [
      account('checking', 'CHECKING', '900'),
      account('zeta', 'CREDIT_CARD', '0'),
      account('small', 'CREDIT_CARD', '-20'),
      account('old', 'CREDIT_CARD', '-500', { archived: true }),
      account('big', 'CREDIT_CARD', '-300.25'),
      account('alpha', 'CREDIT_CARD', '10'),
    ];
    expect(payableCards(list).map((card) => card.id)).toEqual(['big', 'small', 'alpha', 'zeta']);
  });
});

describe('paidFromChoices', () => {
  it('offers open accounts that are not cards, in the card’s currency', () => {
    const list = [
      account('checking', 'CHECKING', '900'),
      account('euros', 'CHECKING', '5', { currency: 'EUR' }),
      account('closed', 'SAVINGS', '5', { archived: true }),
      account('card', 'CREDIT_CARD', '-5'),
      account('cash', 'CASH', '5'),
    ];
    expect(paidFromChoices(list, 'USD').map((a) => a.id)).toEqual(['checking', 'cash']);
  });
});

describe('amountFor', () => {
  it('gives the balance only while the card owes, and the minimum only when one is reported', () => {
    expect(amountFor('balance', '120.5', null)).toBe('120.5');
    expect(amountFor('balance', '0', null)).toBeNull();
    expect(amountFor('minimum', '120.5', '35.0000')).toBe('35');
    expect(amountFor('minimum', '120.5', null)).toBeNull();
    expect(amountFor('minimum', '120.5', undefined)).toBeNull();
    expect(amountFor('other', '120.5', '35')).toBeNull();
  });
});

describe('lumpTotal', () => {
  it('adds exactly, and says nothing while a row is empty', () => {
    expect(lumpTotal(['0.1', '0.2'])).toBe('0.3000');
    expect(lumpTotal(['10', ''])).toBeNull();
    expect(lumpTotal([])).toBeNull();
    expect(lumpTotal(['10', 'abc'])).toBeNull();
  });
});

describe('what a payment did besides', () => {
  it('says the debt plan counted it, and which bill was marked paid', () => {
    expect(
      effectLines(
        {
          debtPaymentId: 'dp-1',
          debtNotUpdated: null,
          billPaid: { billId: 'b', name: 'Amex payment' },
        },
        tools,
      ),
    ).toEqual(['cardPay.counted', 'cardPay.billPaid {"bill":"Amex payment"}']);
  });

  it('gives the reason a debt refused, and a general one for a reason it has not heard of', () => {
    expect(effectLines({ debtNotUpdated: 'invalid-date' }, tools)).toEqual([
      'cardPay.debtNotUpdated.invalid-date',
    ]);
    expect(effectLines({ debtNotUpdated: 'conflict' }, tools)).toEqual([
      'cardPay.debtNotUpdated.conflict',
    ]);
    expect(effectLines({ debtNotUpdated: 'something-new' }, tools)).toEqual([
      'cardPay.debtNotUpdated.unknown',
    ]);
  });

  it('says what it counts toward the month’s planned extra (#172)', () => {
    expect(
      effectLines(
        { plannedExtra: { plannedExtraId: 'pe-1', month: '2026-08', part: '1400.0000' } },
        tools,
        'USD',
      ),
    ).toEqual(['cardPay.countedExtra {"part":"USD 1400.0000","month":"2026-08"}']);
  });

  it('says nothing for a server that sends none of it', () => {
    expect(effectLines({}, tools)).toEqual([]);
    expect(
      effectLines({ debtPaymentId: null, debtNotUpdated: null, billPaid: null }, tools),
    ).toEqual([]);
  });
});

describe('the notices', () => {
  const names = new Map([
    ['amex', 'Amex'],
    ['visa', 'Visa'],
  ]);
  const nameOf = (id: string) => names.get(id) ?? '';

  it('tells a single card’s payment in one line, then its extras', () => {
    const response: CardPaymentsResponse = {
      groupId: null,
      total: '300.0000',
      currency: 'USD',
      payments: [
        {
          accountId: 'amex',
          transferGroupId: 'tg',
          amount: '300.0000',
          debtPaymentId: 'dp',
          debtNotUpdated: null,
          billPaid: { billId: 'b', name: 'Amex payment' },
        },
      ],
    };
    expect(lumpSumNotice(response, nameOf, 'USD', tools)).toEqual([
      'cardPay.paidOne {"card":"Amex","amount":"USD 300.0000"}',
      'cardPay.counted',
      'cardPay.billPaid {"bill":"Amex payment"}',
    ]);
  });

  it('tells a lump sum by its total and names the card each extra belongs to', () => {
    const response: CardPaymentsResponse = {
      groupId: 'g',
      total: '350.0000',
      payments: [
        { accountId: 'amex', transferGroupId: 'a', amount: '300', debtPaymentId: 'dp' },
        { accountId: 'visa', transferGroupId: 'b', amount: '50', debtNotUpdated: 'conflict' },
      ],
    };
    const lines = lumpSumNotice(response, nameOf, 'USD', tools);
    expect(lines[0]).toBe('cardPay.paidMany {"count":2,"total":"USD 350.0000"}');
    expect(lines[1]).toContain('"card":"Amex"');
    expect(lines[1]).toContain('cardPay.counted');
    expect(lines[2]).toContain('"card":"Visa"');
    expect(lines[2]).toContain('cardPay.debtNotUpdated.conflict');
  });

  it('adds the extras to Pay from’s own sentence, from the server’s figure', () => {
    const lines = payFromNotice(
      {
        transferGroupId: 'tg',
        transactionId: 't',
        date: '2026-08-02',
        amount: '200.0000',
        currency: 'USD',
        fromAccountId: 'c',
        fromAccountName: 'Checking',
        itemsPaid: 1,
        debtPaymentId: 'dp',
      },
      tools,
    );
    expect(lines).toEqual(['card.paidNotice {"amount":"USD 200.0000"}', 'cardPay.counted']);
  });
});
