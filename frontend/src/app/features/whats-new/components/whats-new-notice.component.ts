import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ReleaseNotesService } from '../data/release-notes.service';

const STORAGE_KEY = 'budgetowl.whatsNewDismissed';

/**
 * Home's one-line "Updated to 0.5.1 · See what's new". It shows when the newest release the
 * server lists is not the one this browser last dismissed. A convenience: a failed read, or no
 * release at all, shows nothing, and so does storage that will not answer.
 */
@Component({
  selector: 'app-whats-new-notice',
  imports: [RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (version(); as current) {
      <div class="alert notice" role="status">
        <p>
          {{ 'whatsNew.notice' | t: { version: current } }} ·
          <a class="link" routerLink="/whats-new" (click)="dismiss(current)">{{
            'whatsNew.seeIt' | t
          }}</a>
        </p>
        <button type="button" class="btn btn-secondary btn-small" (click)="dismiss(current)">
          {{ 'common.dismiss' | t }}
        </button>
      </div>
    }
  `,
  styles: `
    .notice {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
    }
  `,
})
export class WhatsNewNoticeComponent {
  private readonly service = inject(ReleaseNotesService);
  private readonly releases = rxResource({ stream: () => this.service.list() });
  private readonly dismissed = signal<string | null>(readDismissed());

  protected readonly version = computed(() => {
    const newest = this.releases.hasValue() ? this.releases.value()[0]?.version : undefined;
    return newest && newest !== this.dismissed() ? newest : null;
  });

  protected dismiss(version: string): void {
    this.dismissed.set(version);
    try {
      localStorage.setItem(STORAGE_KEY, version);
    } catch {
      // Private window or blocked site data: it is back next visit, which is harmless.
    }
  }
}

function readDismissed(): string | null {
  try {
    return localStorage.getItem(STORAGE_KEY);
  } catch {
    return null;
  }
}
