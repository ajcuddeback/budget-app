import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { BytesPipe, CountPipe, DateTimePipe, SpanPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { AdminService } from '../data/admin.service';
import {
  HealthWarning,
  SystemHealth,
  connectionsKeySourceKey,
  connectionsKeyWarningKey,
  failureReasonKey,
  jobNameKey,
  jobResultIsBad,
  jobResultKey,
  rowCountKey,
  warningKey,
} from '../data/health.models';

/**
 * Admin → System health (docs/features/system-health.md, ADR-0070): is this server alright.
 *
 * **Read-only.** One `GET`, no parameters, no control on the page that changes anything — the
 * Refresh button reads it again. Administrator-only like the rest of the console: the route's guard
 * is a courtesy and `403 not-instance-admin` is the control.
 *
 * The cues ("worth a look") are the server's, so the web and the phone point at the same things
 * with the same thresholds; this page only words them.
 */
@Component({
  selector: 'app-system-health-page',
  imports: [
    TranslatePipe,
    ErrorAlertComponent,
    RouterLink,
    DateTimePipe,
    BytesPipe,
    CountPipe,
    SpanPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './system-health.page.html',
  styleUrl: './system-health.page.css',
})
export class SystemHealthPage {
  private readonly service = inject(AdminService);
  private readonly i18n = inject(I18nService);

  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly health = signal<SystemHealth | null>(null);

  protected readonly jobName = jobNameKey;
  protected readonly jobResult = jobResultKey;
  protected readonly jobBad = jobResultIsBad;
  protected readonly rowLabel = rowCountKey;
  protected readonly failureReason = failureReasonKey;
  protected readonly keySourceKey = connectionsKeySourceKey;
  protected readonly keyWarningKey = connectionsKeyWarningKey;

  /** Each cue as its sentence, with the job's name or the threshold filled in. */
  protected readonly cues = computed(() => {
    const current = this.health();
    if (!current) {
      return [];
    }
    return current.warnings.map((warning) => this.sentence(warning, current));
  });

  constructor() {
    void this.load();
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      this.health.set(await firstValueFrom(this.service.health()));
    } catch (failure) {
      this.error.set(asApiError(failure));
    } finally {
      this.loading.set(false);
    }
  }

  private sentence(warning: HealthWarning, health: SystemHealth): string {
    const key: MessageKey = warningKey(warning.code);
    return this.i18n.t(key, {
      job: warning.job ? this.i18n.t(jobNameKey(warning.job)) : '',
      age: this.i18n.formatSpan(health.thresholds.backupStaleAfterHours * 3600),
      percent: health.thresholds.diskFreeWarningPercent,
      time: this.i18n.formatDateTime(warning.at ?? null),
    });
  }
}
