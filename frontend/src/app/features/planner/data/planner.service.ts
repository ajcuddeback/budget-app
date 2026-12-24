import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from '../../../core/auth.models';
import {
  AppliedChange,
  ApplyChangeRequest,
  ChangePayload,
  Comparison,
  ComparisonRun,
  CreateChangeRequest,
  CreateScenarioRequest,
  RenameScenarioRequest,
  Scenario,
  ScenarioChange,
} from './planner.models';

const BASE = '/api/scenarios';

/**
 * The household's scenarios. No household id anywhere: the server resolves it from the caller's
 * membership (ADR-0017). Every figure comes from the server; nothing here does money arithmetic.
 *
 * The list, one scenario and a comparison share one rate limit (30 reads a minute), so a `429`
 * can come from any of them.
 */
@Injectable({ providedIn: 'root' })
export class PlannerService {
  private readonly http = inject(HttpClient);

  list(): Observable<Page<Scenario>> {
    return this.http.get<Page<Scenario>>(BASE, { params: { page: 0, size: 50 } });
  }

  get(id: string): Observable<Scenario> {
    return this.http.get<Scenario>(this.path(id));
  }

  create(request: CreateScenarioRequest): Observable<Scenario> {
    return this.http.post<Scenario>(BASE, request);
  }

  rename(id: string, request: RenameScenarioRequest): Observable<Scenario> {
    return this.http.patch<Scenario>(this.path(id), request);
  }

  remove(id: string): Observable<void> {
    return this.http.delete<void>(this.path(id));
  }

  /** @param month `YYYY-MM`, this month to 24 months ahead. */
  comparison(id: string, month: string): Observable<Comparison> {
    return this.http.get<Comparison>(`${this.path(id)}/comparison`, { params: { month } });
  }

  /** The next 12 months from next month. Shares the comparison's rate limit. */
  run(id: string): Observable<ComparisonRun> {
    return this.http.get<ComparisonRun>(`${this.path(id)}/months`);
  }

  addChange(id: string, request: CreateChangeRequest): Observable<ScenarioChange> {
    return this.http.post<ScenarioChange>(`${this.path(id)}/changes`, request);
  }

  /** Replaces what a change sets; it is re-made against the real item as it is now. */
  replaceChange(id: string, changeId: string, payload: ChangePayload): Observable<ScenarioChange> {
    return this.http.patch<ScenarioChange>(this.changePath(id, changeId), { payload });
  }

  removeChange(id: string, changeId: string): Observable<void> {
    return this.http.delete<void>(this.changePath(id, changeId));
  }

  apply(id: string, changeId: string, request: ApplyChangeRequest): Observable<AppliedChange> {
    return this.http.post<AppliedChange>(`${this.changePath(id, changeId)}/apply`, request);
  }

  private path(id: string): string {
    return `${BASE}/${encodeURIComponent(id)}`;
  }

  private changePath(id: string, changeId: string): string {
    return `${this.path(id)}/changes/${encodeURIComponent(changeId)}`;
  }
}
