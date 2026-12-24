import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import {
  TransactionFormValue,
  buildTransactionCreate,
  buildTransactionPatch,
  lineMagnitude,
  patchIsEmpty,
} from './transaction-patch';
import { Transaction, isSplit, needsCategory, splitsOf, tagsOf } from './transaction.models';
import { TransactionsService } from './transactions.service';

const SHOP: Transaction = {
  id: 't1',
  accountId: 'a1',
  accountName: 'Current',
  date: '2026-11-11',
  amount: '-42.5000',
  currency: 'GBP',
  payeeId: 'p1',
  payeeName: 'Tesco',
  categoryId: 'c3',
  categoryName: 'Groceries',
  categoryParentName: null,
  note: 'weekly shop',
  status: 'CLEARED',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-11-11T09:00:00Z',
  updatedAt: '2026-11-11T09:00:00Z',
  version: 2,
  splits: [],
  tags: [],
};

/** The same shop, split: £30 of groceries and £12.50 of household. */
const SPLIT_SHOP: Transaction = {
  ...SHOP,
  categoryId: null,
  categoryName: null,
  splits: [
    {
      id: 's1',
      categoryId: 'c3',
      categoryName: 'Groceries',
      categoryParentName: null,
      amount: '-30.0000',
    },
    {
      id: 's2',
      categoryId: 'c4',
      categoryName: 'Household',
      categoryParentName: null,
      amount: '-12.5000',
    },
  ],
  tags: [{ id: 'g1', name: 'Vacation' }],
};

const form = (overrides: Partial<TransactionFormValue> = {}): TransactionFormValue => ({
  accountId: 'a1',
  date: '2026-11-11',
  direction: 'out',
  amount: '42.50',
  payeeName: 'Tesco',
  categoryId: 'c3',
  note: 'weekly shop',
  status: 'CLEARED',
  envelopeId: '',
  ...overrides,
});

const LINES = [
  { amount: '30', categoryId: 'c3' },
  { amount: '12.50', categoryId: 'c4' },
];

describe('reading a row’s splits and tags', () => {
  it('reads an older server’s row, with neither field, as unsplit and untagged', () => {
    const older: Transaction = { ...SHOP };
    delete older.splits;
    delete older.tags;

    expect(splitsOf(older)).toEqual([]);
    expect(tagsOf(older)).toEqual([]);
    expect(isSplit(older)).toBe(false);
  });

  it('says a split row needs a category only when one of its lines has none', () => {
    expect(needsCategory(SPLIT_SHOP)).toBe(false);
    const missing: Transaction = {
      ...SPLIT_SHOP,
      splits: [SPLIT_SHOP.splits![0], { ...SPLIT_SHOP.splits![1], categoryId: null }],
    };
    expect(needsCategory(missing)).toBe(true);
  });

  it('says an unsplit row needs one when it has none, and a transfer or correction never', () => {
    expect(needsCategory({ ...SHOP, categoryId: null })).toBe(true);
    expect(needsCategory(SHOP)).toBe(false);
    expect(needsCategory({ ...SHOP, categoryId: null, transfer: true })).toBe(false);
    expect(needsCategory({ ...SHOP, categoryId: null, balanceCorrection: true })).toBe(false);
  });

  it('opens a line unsigned and without the server’s trailing zeros', () => {
    expect(lineMagnitude(SPLIT_SHOP.splits![1])).toBe('12.5');
  });
});

describe('buildTransactionCreate with splits and tags', () => {
  it('signs every line by the direction and sends no category of its own', () => {
    const request = buildTransactionCreate(form({ splits: LINES }));

    expect(request.splits).toEqual([
      { amount: '-30', categoryId: 'c3' },
      { amount: '-12.50', categoryId: 'c4' },
    ]);
    expect(request.amount).toBe('-42.50');
    expect('categoryId' in request).toBe(false);
  });

  it('leaves money in positive, and a line with no category without one', () => {
    const request = buildTransactionCreate(
      form({ direction: 'in', splits: [LINES[0], { amount: '12.50', categoryId: '' }] }),
    );

    expect(request.splits).toEqual([{ amount: '30', categoryId: 'c3' }, { amount: '12.50' }]);
  });

  it('never puts a split row in an envelope', () => {
    const request = buildTransactionCreate(form({ splits: LINES, envelopeId: 'e1' }));

    expect(request.envelopeId).toBeUndefined();
  });

  it('sends no splits when not splitting, and the tags only when there are some', () => {
    expect(buildTransactionCreate(form({ splits: null })).splits).toBeUndefined();
    expect(buildTransactionCreate(form({ tags: [] })).tags).toBeUndefined();
    expect(buildTransactionCreate(form({ tags: ['Vacation', 'reimbursable'] })).tags).toEqual([
      'Vacation',
      'reimbursable',
    ]);
  });
});

describe('buildTransactionPatch with splits and tags', () => {
  it('splits an unsplit row by sending the lines and no category', () => {
    const patch = buildTransactionPatch(SHOP, form({ splits: LINES }));

    expect(patch.splits).toEqual([
      { amount: '-30', categoryId: 'c3' },
      { amount: '-12.50', categoryId: 'c4' },
    ]);
    expect('categoryId' in patch).toBe(false);
  });

  it('sends nothing for a split row whose lines did not change', () => {
    const patch = buildTransactionPatch(
      SPLIT_SHOP,
      form({ categoryId: '', splits: LINES, tags: ['Vacation'] }),
    );

    expect(patchIsEmpty(patch)).toBe(true);
  });

  it('sends the lines when one changes', () => {
    const patch = buildTransactionPatch(
      SPLIT_SHOP,
      form({
        categoryId: '',
        splits: [
          { amount: '30', categoryId: 'c3' },
          { amount: '12.50', categoryId: '' },
        ],
      }),
    );

    expect(patch.splits).toEqual([{ amount: '-30', categoryId: 'c3' }, { amount: '-12.50' }]);
  });

  it('always carries the lines with a new amount, or the server would refuse it', () => {
    const patch = buildTransactionPatch(
      SPLIT_SHOP,
      form({
        amount: '50',
        categoryId: '',
        splits: [
          { amount: '30', categoryId: 'c3' },
          { amount: '20', categoryId: 'c4' },
        ],
      }),
    );

    expect(patch.amount).toBe('-50');
    expect(patch.splits).toHaveLength(2);
  });

  it('unsplits with null lines and the category to return to, in one body', () => {
    const patch = buildTransactionPatch(SPLIT_SHOP, form({ categoryId: 'c3', splits: null }));

    expect(patch.splits).toBeNull();
    expect(patch.categoryId).toBe('c3');
  });

  it('unsplits into "Needs a category" when no category is chosen', () => {
    const patch = buildTransactionPatch(SPLIT_SHOP, form({ categoryId: '', splits: null }));

    expect(patch.splits).toBeNull();
    expect(patch.categoryId).toBeNull();
  });

  it('leaves a split row’s lines alone when the form says nothing about them', () => {
    // No `splits` key at all, as a caller that knows nothing of splits would build it.
    const patch = buildTransactionPatch(SPLIT_SHOP, form({ categoryId: '', note: 'big shop' }));

    expect('splits' in patch).toBe(false);
    expect('categoryId' in patch).toBe(false);
    expect(patch.note).toBe('big shop');
  });

  it('unsplits when the form holds fewer than two lines', () => {
    const patch = buildTransactionPatch(SPLIT_SHOP, form({ categoryId: 'c3', splits: [] }));

    expect(patch.splits).toBeNull();
    expect(patch.categoryId).toBe('c3');
  });

  it('treats tags as the server does: the same names in any order or case are no change', () => {
    const tagged: Transaction = {
      ...SHOP,
      tags: [
        { id: 'g1', name: 'Vacation' },
        { id: 'g2', name: 'reimbursable' },
      ],
    };

    expect(
      'tags' in buildTransactionPatch(tagged, form({ tags: ['Reimbursable', 'vacation'] })),
    ).toBe(false);
    expect(buildTransactionPatch(tagged, form({ tags: ['Vacation'] })).tags).toEqual(['Vacation']);
    expect(buildTransactionPatch(tagged, form({ tags: [] })).tags).toBeNull();
  });

  it('leaves tags alone when the form says nothing about them', () => {
    expect(
      'tags' in buildTransactionPatch(SPLIT_SHOP, form({ categoryId: '', splits: LINES })),
    ).toBe(false);
  });
});

describe('TransactionsService with a tag', () => {
  let http: HttpTestingController;
  let service: TransactionsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(TransactionsService);
  });

  afterEach(() => http.verify());

  it('sends tagId only when a tag is chosen', () => {
    service.list({ tagId: 'g1' }).subscribe();
    const tagged = http.expectOne((candidate) => candidate.url === '/api/transactions');
    expect(tagged.request.params.get('tagId')).toBe('g1');
    tagged.flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });

    service.list({ tagId: '' }).subscribe();
    const plain = http.expectOne((candidate) => candidate.url === '/api/transactions');
    expect(plain.request.params.has('tagId')).toBe(false);
    plain.flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
  });

  it('posts the lines and tags in the body as strings', () => {
    service.create(buildTransactionCreate(form({ splits: LINES, tags: ['Vacation'] }))).subscribe();
    const request = http.expectOne('/api/transactions');
    expect(request.request.body).toEqual(
      expect.objectContaining({
        amount: '-42.50',
        splits: [
          { amount: '-30', categoryId: 'c3' },
          { amount: '-12.50', categoryId: 'c4' },
        ],
        tags: ['Vacation'],
      }),
    );
    request.flush(SPLIT_SHOP);
  });
});
