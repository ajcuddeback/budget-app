import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from '../../../core/auth.models';
import { ImportCardRule } from './import.models';

/**
 * The card payment rules an import saved for a card (#65): listed and removable on the card's page.
 * Rules are made by an import, never here, and a rule only ever pre-selects a card. No household id:
 * the server resolves it, and refuses a `VIEWER` the delete whatever this client offered.
 */
@Injectable({ providedIn: 'root' })
export class ImportCardRulesService {
  private readonly http = inject(HttpClient);

  list(accountId: string): Observable<Page<ImportCardRule>> {
    return this.http.get<Page<ImportCardRule>>(this.base(accountId));
  }

  remove(accountId: string, ruleId: string): Observable<void> {
    return this.http.delete<void>(`${this.base(accountId)}/${encodeURIComponent(ruleId)}`);
  }

  private base(accountId: string): string {
    return `/api/accounts/${encodeURIComponent(accountId)}/import-card-rules`;
  }
}
