import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import { HoldingsRange } from './investment.models';
import { Move, Moves, RecordMoveRequest } from './moves.models';

/**
 * Money moved between an account and an investment (#161). No household id anywhere: the server
 * resolves it from the caller's verified membership (ADR-0017).
 */
@Injectable({ providedIn: 'root' })
export class MovesService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  private base(id: string): string {
    return `/api/assets/${encodeURIComponent(id)}/moves`;
  }

  list(id: string, range: HoldingsRange): Observable<Moves> {
    return this.http.get<Moves>(this.base(id), { params: { range } });
  }

  /** Add money or Take money out: the account's row and the move together (rule 13). */
  record(id: string, request: RecordMoveRequest): Observable<Move> {
    return this.writes.post<Move>(this.base(id), request);
  }

  /** Undo: a row it wrote goes with it; a row it only filed stays. */
  undo(id: string, moveId: string): Observable<void> {
    return this.http.delete<void>(`${this.base(id)}/${encodeURIComponent(moveId)}`);
  }

  /** "Moved to an investment" / "Came from an investment" on a ledger row. */
  file(transactionId: string, assetId: string): Observable<Move> {
    return this.http.put<Move>(
      `/api/transactions/${encodeURIComponent(transactionId)}/investment-move`,
      { assetId },
    );
  }

  /** Takes a row out of money moved; it needs a category again. */
  unfile(transactionId: string): Observable<void> {
    return this.http.delete<void>(
      `/api/transactions/${encodeURIComponent(transactionId)}/investment-move`,
    );
  }
}
