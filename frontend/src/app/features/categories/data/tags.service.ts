import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from '../../../core/auth.models';
import { TAGS_PER_HOUSEHOLD, Tag } from './tag.models';

const BASE = '/api/tags';

/**
 * The household's tags (#96).
 *
 * No household id anywhere: the server resolves it from the caller's membership, and a tag id that
 * is not the household's answers `404` like a missing one (ADR-0017). There is no create: a tag is
 * made by naming it on a transaction.
 */
@Injectable({ providedIn: 'root' })
export class TagsService {
  private readonly http = inject(HttpClient);

  /** By name. A household holds at most {@link TAGS_PER_HOUSEHOLD}, so one page is all of them. */
  list(): Observable<Page<Tag>> {
    return this.http.get<Page<Tag>>(BASE, { params: { page: 0, size: TAGS_PER_HOUSEHOLD } });
  }

  /** `409 tag-name-taken` when another tag has the name; the screen then offers a merge. */
  rename(id: string, name: string): Observable<Tag> {
    return this.http.patch<Tag>(`${BASE}/${encodeURIComponent(id)}`, { name });
  }

  /** Moves every transaction to `intoTagId` and removes this tag. Answers the tag merged into. */
  merge(id: string, intoTagId: string): Observable<Tag> {
    return this.http.post<Tag>(`${BASE}/${encodeURIComponent(id)}/merge`, { intoTagId });
  }

  /** Takes the tag off every transaction. Moves no money. */
  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }
}
