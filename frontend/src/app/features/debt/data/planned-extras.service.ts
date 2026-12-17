import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CreatePlannedExtraRequest,
  PlannedExtra,
  PlannedExtraLimits,
  PlannedExtraPage,
  UpdatePlannedExtraRequest,
} from './planned-extra.models';

const BASE = '/api/debt-plan/planned-extras';

/**
 * Planned extra payments (#68, ADR-0057): an amount for one month, for one debt or for *Let the
 * plan decide*. No household id anywhere; the server takes it from the session. A `VIEWER` may
 * read and is refused every write, and the screens offer them no control for one.
 */
@Injectable({ providedIn: 'root' })
export class PlannedExtrasService {
  private readonly http = inject(HttpClient);

  /**
   * One page, oldest month first.
   *
   * @param filter `debtId` is that debt's own rows only; `from` is that month (`YYYY-MM`) and later.
   */
  list(
    filter: { debtId?: string; month?: string; from?: string } = {},
    size = 100,
  ): Observable<PlannedExtraPage> {
    let params = new HttpParams().set('size', size);
    for (const [name, value] of Object.entries(filter)) {
      params = params.set(name, value);
    }
    return this.http.get<PlannedExtraPage>(BASE, { params });
  }

  /**
   * The most each debt, and the plan as a whole, can take in `month` without overpaying (#128).
   * `excludeId` leaves the row being edited out of the sum. A past month is
   * `422 planned-extra-month-past`; a server a release behind answers 404.
   */
  limits(month: string, excludeId?: string): Observable<PlannedExtraLimits> {
    let params = new HttpParams().set('month', month);
    if (excludeId) {
      params = params.set('excludeId', excludeId);
    }
    return this.http.get<PlannedExtraLimits>(`${BASE}/limits`, { params });
  }

  /** This month or later; a past month is `422 planned-extra-month-past`. */
  create(request: CreatePlannedExtraRequest): Observable<PlannedExtra> {
    return this.http.post<PlannedExtra>(BASE, request);
  }

  /** Carries the version that was read. A row with payments linked cannot move or drop below them. */
  update(id: string, request: UpdatePlannedExtraRequest): Observable<PlannedExtra> {
    return this.http.patch<PlannedExtra>(`${BASE}/${encodeURIComponent(id)}`, request);
  }

  /** The payments linked to it stay, unlinked. A past row may be deleted. */
  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }
}
