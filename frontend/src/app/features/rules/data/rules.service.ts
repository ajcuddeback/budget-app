import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from '../../../core/auth.models';
import {
  ApplyPreview,
  ReplaceRuleRequest,
  Rule,
  RuleRequest,
  RuleRun,
  RulesOverview,
  RulesSummary,
  UndoResult,
} from './rules.models';

const BASE = '/api/rules';

/**
 * The household's rules. No household id anywhere: the server resolves it from the caller's
 * membership, and an id from another household answers `404` (ADR-0017).
 */
@Injectable({ providedIn: 'root' })
export class RulesService {
  private readonly http = inject(HttpClient);

  /** Every rule, in order: the server caps them, so this is one page. */
  list(): Observable<Page<Rule>> {
    return this.http.get<Page<Rule>>(BASE);
  }

  /** Every kind of rule, each with what it matched recently (`docs/features/rules.md`). */
  overview(): Observable<RulesOverview> {
    return this.http.get<RulesOverview>(`${BASE}/overview`);
  }

  /** Whether the menus list Rules: a bank connected, or any rule at all. */
  summary(): Observable<RulesSummary> {
    return this.http.get<RulesSummary>(`${BASE}/summary`);
  }

  create(request: RuleRequest): Observable<Rule> {
    return this.http.post<Rule>(BASE, request);
  }

  replace(id: string, request: ReplaceRuleRequest): Observable<Rule> {
    return this.http.patch<Rule>(`${BASE}/${encodeURIComponent(id)}`, request);
  }

  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }

  /** Every rule's id, in the new order. A list that no longer matches is `409 stale-version`. */
  reorder(ids: readonly string[]): Observable<Page<Rule>> {
    return this.http.put<Page<Rule>>(`${BASE}/order`, { ids });
  }

  previewApply(id: string): Observable<ApplyPreview> {
    return this.http.post<ApplyPreview>(`${BASE}/${encodeURIComponent(id)}/apply-preview`, null);
  }

  apply(id: string): Observable<RuleRun> {
    return this.http.post<RuleRun>(`${BASE}/${encodeURIComponent(id)}/apply`, null);
  }

  undo(runId: string): Observable<UndoResult> {
    return this.http.post<UndoResult>(`/api/rule-runs/${encodeURIComponent(runId)}/undo`, null);
  }
}
