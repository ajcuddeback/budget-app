import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

/** One released version, as `GET /api/release-notes` lists it in `releases`, newest first. */
export interface Release {
  readonly version: string;
  /** `yyyy-MM-dd`. */
  readonly date: string;
  readonly whatsNew: readonly string[];
  readonly fixed: readonly string[];
}

@Injectable({ providedIn: 'root' })
export class ReleaseNotesService {
  private readonly http = inject(HttpClient);

  list(): Observable<Release[]> {
    return this.http
      .get<{ releases: Release[] }>('/api/release-notes')
      .pipe(map((body) => body.releases));
  }
}
