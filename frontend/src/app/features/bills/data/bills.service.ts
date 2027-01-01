import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { Page } from '../../../core/auth.models';
import {
  Bill,
  BillSuggestion,
  BillTermsRow,
  BillOccurrence,
  BillsPage,
  CreateBillRequest,
  RecordStatusRequest,
  SetAside,
  SetAsideRequest,
  UpdateBillRequest,
} from './bills.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';

const BASE = '/api/bills';

/**
 * The household's bills, and what it has recorded about them.
 *
 * No household id in any path or body: the server resolves it from the caller's verified
 * membership (ADR-0017). An id in a path is a lookup key — another household's answers `404`.
 *
 * **An occurrence is addressed by its due date, not by an id**, because for most of its life it
 * has no row (ADR-0032). `PUT` rather than `POST`: the URL is valid before anything exists at it,
 * and recording the same status twice is the same request twice.
 */
@Injectable({ providedIn: 'root' })
export class BillsService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  /**
   * What the bills read so far say about saving up (#212): whether the server offers it, and which
   * bills save up. Null until a read has answered. Only ever widened: a hint, never a figure.
   */
  private readonly seenSaveUp = signal<{ offered: boolean; saving: ReadonlySet<string> } | null>(
    null,
  );

  /**
   * Whether a payment of `billId` may have moved money back from savings, by the bills already
   * read (the shell reads this month's on every page): the server offers saving up, or that bill
   * saves up. False before any read, and always on a server a release behind, which sends neither,
   * so the delete confirmation asks nothing more of it.
   */
  mayHaveSavings(billId: string): boolean {
    const seen = this.seenSaveUp();
    return seen !== null && (seen.offered || seen.saving.has(billId));
  }

  private noteSaveUp(page: BillsPage): void {
    const seen = this.seenSaveUp();
    const saving = new Set(seen?.saving ?? []);
    for (const bill of page.content ?? []) {
      if (bill.saveUp) {
        saving.add(bill.id);
      }
    }
    this.seenSaveUp.set({ offered: seen?.offered === true || page.saveUpOffered === true, saving });
  }

  /**
   * One month's bills, each with the occurrences its schedule implies.
   *
   * @param period `YYYY-MM`. Required by the server: defaulting to "now" there would make the
   *   answer depend on the server's clock rather than on the person's.
   * @param includeInactive retired bills as well, so the screen can list them separately without
   *   a second round trip that could disagree with the first.
   */
  list(period: string, includeInactive = true): Observable<BillsPage> {
    return this.http
      .get<BillsPage>(BASE, { params: { period, includeInactive } })
      .pipe(tap((page) => this.noteSaveUp(page)));
  }

  get(id: string, period: string): Observable<Bill> {
    return this.http.get<Bill>(`${BASE}/${encodeURIComponent(id)}`, { params: { period } });
  }

  create(request: CreateBillRequest): Observable<Bill> {
    return this.http.post<Bill>(BASE, request);
  }

  /** #98: steady charges with no bill. `today` is the device's own date (ADR-0043). */
  suggestions(today: string): Observable<Page<BillSuggestion>> {
    return this.http.get<Page<BillSuggestion>>('/api/bill-suggestions', { params: { today } });
  }

  /** "Not a bill": that payee is not offered again. */
  dismissSuggestion(payeeId: string): Observable<void> {
    return this.http.post<void>('/api/bill-suggestions/dismissals', { payeeId });
  }

  undismissSuggestion(payeeId: string): Observable<void> {
    return this.http.delete<void>(
      `/api/bill-suggestions/dismissals/${encodeURIComponent(payeeId)}`,
    );
  }

  /** "Already have it": this payee's charges on this account pay that bill. */
  linkSuggestion(payeeId: string, accountId: string, billId: string): Observable<void> {
    return this.http.post<void>('/api/bill-suggestions/links', { payeeId, accountId, billId });
  }

  update(id: string, request: UpdateBillRequest): Observable<Bill> {
    return this.http.patch<Bill>(`${BASE}/${encodeURIComponent(id)}`, request);
  }

  /** Deletes the bill and everything recorded about it. No transaction is deleted (ADR-0025). */
  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }

  /**
   * Records a status against one occurrence — the one-tap action on the page.
   *
   * @param dueDate `YYYY-MM-DD`, the occurrence's own date and not the month it falls in. Keying
   *   on the month would cap a weekly bill at one settled payment out of four or five.
   */
  record(id: string, dueDate: string, request: RecordStatusRequest): Observable<BillOccurrence> {
    return this.writes.put<BillOccurrence>(
      `${BASE}/${encodeURIComponent(id)}/occurrences/${encodeURIComponent(dueDate)}`,
      request,
    );
  }

  /**
   * Forgets what was recorded, so the date reads as its projection again.
   *
   * **Not the same as recording `DUE`**: that is an assertion, and this is the absence of one.
   */
  forget(id: string, dueDate: string): Observable<void> {
    return this.http.delete<void>(
      `${BASE}/${encodeURIComponent(id)}/occurrences/${encodeURIComponent(dueDate)}`,
    );
  }

  /**
   * The rows this bill's amount has had, **oldest first** (ADR-0056). Any member may read. A server
   * a release behind answers `404`, and the caller shows no history rather than an error.
   */
  termsHistory(id: string): Observable<BillTermsRow[]> {
    return this.http.get<BillTermsRow[]>(`${BASE}/${encodeURIComponent(id)}/terms`);
  }

  /**
   * "Set aside" for a bill saving up (#212): records a transfer into its savings account, or links
   * the bank's money-in row there. `409 bill-not-saving-up` for a bill that is not.
   */
  setAside(id: string, request: SetAsideRequest): Observable<SetAside> {
    return this.writes.post<SetAside>(`${BASE}/${encodeURIComponent(id)}/set-asides`, request);
  }

  /**
   * "Move $600 from Savings", later (#212): for a payment made from another account and not moved.
   * The server links the bank's transfer when there is one, else records the move. With the
   * `transactionId` it was offered (`bankTransferToLink`), it links that one or refuses.
   */
  moveFromSavings(id: string, dueDate: string, transactionId?: string): Observable<BillOccurrence> {
    return this.writes.post<BillOccurrence>(
      `${BASE}/${encodeURIComponent(id)}/occurrences/${encodeURIComponent(dueDate)}/move-from-savings`,
      transactionId ? { transactionId } : {},
    );
  }

  /** Removes a row; the amount falls back to the row before it. The first row stays (`409`). */
  removeTerms(id: string, termsId: string): Observable<void> {
    return this.http.delete<void>(
      `${BASE}/${encodeURIComponent(id)}/terms/${encodeURIComponent(termsId)}`,
    );
  }
}
