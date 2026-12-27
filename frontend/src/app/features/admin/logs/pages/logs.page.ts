import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { debounceTime, firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../../core/api-error';
import { CountPipe } from '../../../../core/i18n/format.pipes';
import { I18nService } from '../../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../../shared/components/error-alert.component';
import { LogEntryDialogComponent, LogEntryView } from '../components/log-entry-dialog.component';
import { LogEntryListComponent, LogRowView } from '../components/log-entry-list.component';
import { LogFiltersComponent, LogFiltersForm } from '../components/log-filters.component';
import { LogChangeRowView } from '../components/log-changes.component';
import { LogLevelRowView } from '../components/log-level-row.component';
import { LogSettingsComponent, LogSettingsNotice } from '../components/log-settings.component';
import {
  DEFAULT_FILTERS,
  LevelFilter,
  LogArea,
  LogEntryDetail,
  LogFilters,
  LogPage,
  LogSettings,
  SEARCH_MAX_LENGTH,
  SetLogLevelRequest,
  TimePreset,
  areaKey,
  changeWords,
  exportFileName,
  levelIsLoud,
  levelKey,
  logQueryParams,
  oneRequestFilters,
  presetRange,
  isSettableLogLevel,
  takesDuration,
} from '../data/logs.models';
import { LogsService } from '../data/logs.service';

/**
 * Admin → Logs (docs/features/logs.md, ADR-0090): what the server did, newest first, and how much
 * detail it keeps and for how long.
 *
 * The administrator's alone, like the rest of the console: the route's guard is a courtesy and
 * `403 not-instance-admin` is the control. Every line of log text is the server's, after its
 * redaction, and is rendered by interpolation only.
 *
 * The time window is fixed when the filters change and kept while paging, so Older never skips or
 * repeats a line because new ones arrived in between.
 */
@Component({
  selector: 'app-logs-page',
  imports: [
    RouterLink,
    TranslatePipe,
    CountPipe,
    ErrorAlertComponent,
    LogFiltersComponent,
    LogEntryListComponent,
    LogEntryDialogComponent,
    LogSettingsComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './logs.page.html',
  styleUrl: './logs.page.css',
})
export class LogsPage {
  private readonly service = inject(LogsService);
  private readonly i18n = inject(I18nService);
  private readonly entriesHeading = viewChild<ElementRef<HTMLElement>>('entriesHeading');

  protected readonly form: LogFiltersForm = new FormGroup({
    time: new FormControl<TimePreset>(DEFAULT_FILTERS.time, { nonNullable: true }),
    level: new FormControl<LevelFilter>(DEFAULT_FILTERS.level, { nonNullable: true }),
    area: new FormControl<LogArea | 'ALL'>(DEFAULT_FILTERS.area, { nonNullable: true }),
    q: new FormControl<string>(DEFAULT_FILTERS.q, {
      nonNullable: true,
      validators: [Validators.maxLength(SEARCH_MAX_LENGTH)],
    }),
  });

  /** The filters the list shows now, and the window they were applied at. */
  protected readonly filters = signal<LogFilters>(DEFAULT_FILTERS);
  private readonly range = signal(presetRange(DEFAULT_FILTERS.time, new Date()));
  private readonly pageIndex = signal(0);

  protected readonly list = signal<LogPage | null>(null);
  protected readonly listLoading = signal(true);
  protected readonly listError = signal<ApiError | null>(null);
  private listRequest = 0;

  protected readonly selectedId = signal<string | null>(null);
  protected readonly detail = signal<LogEntryDetail | null>(null);
  protected readonly detailError = signal<ApiError | null>(null);

  protected readonly downloading = signal<'TEXT' | 'JSON' | null>(null);
  protected readonly downloadTruncated = signal(false);
  protected readonly downloadFailed = signal(false);
  /** Another download was still running on the server: `409 log-export-busy`. */
  protected readonly downloadBusy = signal(false);

  protected readonly settings = signal<LogSettings | null>(null);
  protected readonly settingsError = signal<ApiError | null>(null);
  protected readonly settingsRevision = signal(0);
  protected readonly busyArea = signal<string | null>(null);
  protected readonly levelNotice = signal<LogSettingsNotice | null>(null);
  protected readonly retentionBusy = signal(false);
  protected readonly retentionNotice = signal<LogSettingsNotice | null>(null);

  protected readonly oneRequest = computed(() => this.filters().correlationId !== null);

  protected readonly rows = computed<LogRowView[]>(() =>
    (this.list()?.content ?? []).map((entry) => ({
      id: entry.id,
      time: this.listTime(entry.loggedAt),
      dateTime: entry.loggedAt,
      level: this.levelLabel(entry.level),
      loud: levelIsLoud(entry.level),
      area: this.areaLabel(entry.area),
      message: entry.message,
    })),
  );

  protected readonly hasNewer = computed(() => (this.list()?.page ?? 0) > 0);
  protected readonly hasOlder = computed(() => {
    const current = this.list();
    return current !== null && current.page + 1 < current.totalPages;
  });

  protected readonly entryView = computed<LogEntryView | null>(() => {
    const entry = this.detail();
    if (!entry) {
      return null;
    }
    return {
      time: this.fullTime(entry.loggedAt),
      level: this.levelLabel(entry.level),
      area: this.areaLabel(entry.area),
      logger: entry.logger,
      thread: entry.thread,
      message: entry.message,
      exception: entry.exception,
      correlationId: entry.correlationId,
    };
  });

  protected readonly levelRows = computed<LogLevelRowView[]>(() =>
    (this.settings()?.levels ?? []).map((setting) => {
      const label = this.areaLabel(setting.area);
      const level = this.levelLabel(setting.level);
      return {
        setting,
        label,
        state:
          takesDuration(setting.level) && setting.expiresAt
            ? this.i18n.t('logs.settings.detail.until', {
                level,
                time: this.untilTime(setting.expiresAt),
              })
            : level,
        changed: setting.level !== setting.defaultLevel,
      };
    }),
  );

  /** "Bank sync set to Debug", "You · Dec 27, 14:30", newest first. */
  protected readonly changeRows = computed<LogChangeRowView[]>(() =>
    (this.settings()?.changes ?? []).map((change) => {
      const words = changeWords(change);
      const who = change.byYou
        ? this.i18n.t('logs.changes.you')
        : (change.actorName ?? this.i18n.t('logs.changes.gone'));
      return {
        what: this.i18n.t(words.key, {
          area: words.area === null ? '' : this.areaLabel(words.area),
          level: words.level === null ? '' : this.levelLabel(words.level),
          days: words.days ?? '',
        }),
        by: this.i18n.t('logs.changes.by', { who, time: this.listTime(change.occurredAt) }),
        at: change.occurredAt,
      };
    }),
  );

  protected readonly durations = computed(() =>
    (this.settings()?.debugDurationsHours ?? []).map((hours) => ({
      hours,
      label:
        hours === 1
          ? this.i18n.t('duration.hour')
          : this.i18n.t('duration.hours', { count: hours }),
    })),
  );

  constructor() {
    this.form.valueChanges
      .pipe(debounceTime(300), takeUntilDestroyed())
      .subscribe(() => this.applyForm());
    void this.load();
    void this.loadSettings();
  }

  // ---- the list ------------------------------------------------------------------------------

  /** The form's filters, applied if they differ from what is shown. The correlation id stays. */
  protected applyForm(): void {
    if (this.form.invalid) {
      return;
    }
    const value = this.form.getRawValue();
    const next: LogFilters = { ...value, correlationId: this.filters().correlationId };
    if (sameFilters(next, this.filters())) {
      return;
    }
    this.show(next);
  }

  protected clearRequest(): void {
    this.show({ ...this.filters(), correlationId: null });
  }

  /** One request's story: its correlation id, the widest window, and nothing else narrowing it. */
  protected showRequest(correlationId: string): void {
    const next = oneRequestFilters(correlationId);
    this.form.setValue(
      { time: next.time, level: next.level, area: next.area, q: next.q },
      { emitEvent: false },
    );
    this.closeEntry();
    this.show(next);
    this.entriesHeading()?.nativeElement.focus();
  }

  protected newer(): void {
    this.pageIndex.update((page) => Math.max(0, page - 1));
    void this.load();
  }

  protected older(): void {
    this.pageIndex.update((page) => page + 1);
    void this.load();
  }

  async load(): Promise<void> {
    const request = ++this.listRequest;
    this.listLoading.set(true);
    this.listError.set(null);
    try {
      const page = await firstValueFrom(
        this.service.list(logQueryParams(this.filters(), this.range()), this.pageIndex()),
      );
      if (request === this.listRequest) {
        this.list.set(page);
      }
    } catch (failure) {
      if (request === this.listRequest) {
        this.list.set(null);
        this.listError.set(asApiError(failure));
      }
    } finally {
      if (request === this.listRequest) {
        this.listLoading.set(false);
      }
    }
  }

  /** Reads the list again from now, with the same filters, from the newest page. */
  protected refresh(): void {
    this.show(this.filters());
  }

  private show(filters: LogFilters): void {
    this.filters.set(filters);
    this.range.set(presetRange(filters.time, new Date()));
    this.pageIndex.set(0);
    this.downloadTruncated.set(false);
    void this.load();
  }

  // ---- one entry -----------------------------------------------------------------------------

  protected async openEntry(id: string): Promise<void> {
    this.selectedId.set(id);
    this.detail.set(null);
    this.detailError.set(null);
    try {
      const entry = await firstValueFrom(this.service.entry(id));
      if (this.selectedId() === id) {
        this.detail.set(entry);
      }
    } catch (failure) {
      if (this.selectedId() === id) {
        this.detailError.set(asApiError(failure));
      }
    }
  }

  protected closeEntry(): void {
    this.selectedId.set(null);
    this.detail.set(null);
    this.detailError.set(null);
  }

  // ---- download ------------------------------------------------------------------------------

  /**
   * What the filters show, as a file. Fetched through `HttpClient` so the cookie and the CSRF
   * header behave as for every other call, then handed to the browser untouched — the page neither
   * reads nor rewrites the bytes. The same approach as Insights' CSV.
   */
  protected async download(format: 'TEXT' | 'JSON'): Promise<void> {
    if (this.downloading() !== null) {
      return;
    }
    this.downloading.set(format);
    this.downloadFailed.set(false);
    this.downloadBusy.set(false);
    this.downloadTruncated.set(false);
    try {
      const result = await firstValueFrom(
        this.service.export(logQueryParams(this.filters(), this.range()), format),
      );
      const url = URL.createObjectURL(result.file);
      const link = document.createElement('a');
      link.href = url;
      link.download = exportFileName(format, new Date());
      link.hidden = true;
      // Attached, and revoked on the next task: Safari and older Firefox can cancel a download
      // from a detached link, or one whose URL is revoked in the same task as the click.
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 0);
      this.downloadTruncated.set(result.truncated);
      // The download is now one of the changes to logging; the list shows it.
      void this.refreshChanges();
    } catch (failure) {
      if (asApiError(failure).status === 409) {
        this.downloadBusy.set(true);
      } else {
        this.downloadFailed.set(true);
      }
    } finally {
      this.downloading.set(null);
    }
  }

  // ---- settings ------------------------------------------------------------------------------

  async loadSettings(): Promise<void> {
    this.settingsError.set(null);
    try {
      this.settings.set(await firstValueFrom(this.service.settings()));
      this.settingsRevision.update((revision) => revision + 1);
    } catch (failure) {
      this.settingsError.set(asApiError(failure));
    }
  }

  /**
   * The settings again, for the changes list only: the days box keeps what was typed, so the
   * revision is not bumped. A failure leaves the list as it was.
   */
  private async refreshChanges(): Promise<void> {
    try {
      this.settings.set(await firstValueFrom(this.service.settings()));
    } catch {
      // The list is a convenience; the next load brings it up to date.
    }
  }

  protected applyLevel(change: { area: string; request: SetLogLevelRequest }): Promise<void> {
    return this.sendLevel(change.area, change.request);
  }

  /** Back to the area's own default, which removes its stored row on the server. */
  protected resetLevel(setting: { area: string; defaultLevel: string }): Promise<void> {
    const level = isSettableLogLevel(setting.defaultLevel) ? setting.defaultLevel : 'INFO';
    return this.sendLevel(setting.area, { level });
  }

  private async sendLevel(area: string, request: SetLogLevelRequest): Promise<void> {
    if (this.busyArea() !== null) {
      return;
    }
    this.busyArea.set(area);
    this.levelNotice.set(null);
    try {
      this.settings.set(await firstValueFrom(this.service.setLevel(area, request)));
      this.levelNotice.set({ text: this.i18n.t('logs.settings.detail.saved'), failed: false });
    } catch {
      this.levelNotice.set({ text: this.i18n.t('logs.settings.saveFailed'), failed: true });
    } finally {
      this.busyArea.set(null);
    }
  }

  protected async saveRetention(days: number): Promise<void> {
    const current = this.settings();
    if (!current || this.retentionBusy()) {
      return;
    }
    this.retentionBusy.set(true);
    this.retentionNotice.set(null);
    try {
      const saved = await firstValueFrom(
        this.service.updateSettings({ retentionDays: days, version: current.version }),
      );
      this.settings.set(saved);
      this.settingsRevision.update((revision) => revision + 1);
      this.retentionNotice.set({
        text: this.i18n.t('logs.settings.retention.saved', { days: saved.retentionDays }),
        failed: false,
      });
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 409 && error.code === 'stale-version') {
        // Somebody else saved first: show theirs, and say so, rather than overwrite it.
        await this.loadSettings();
        this.retentionNotice.set({
          text: this.i18n.t('logs.settings.retention.stale'),
          failed: true,
        });
      } else {
        this.retentionNotice.set({ text: this.i18n.t('logs.settings.saveFailed'), failed: true });
      }
    } finally {
      this.retentionBusy.set(false);
    }
  }

  // ---- words ---------------------------------------------------------------------------------

  private levelLabel(level: string): string {
    const key = levelKey(level);
    return key ? this.i18n.t(key) : level;
  }

  private areaLabel(area: string): string {
    const key = areaKey(area);
    return key ? this.i18n.t(key) : area;
  }

  /** "Dec 27, 09:00:14" — a log is read to the second. */
  private listTime(iso: string): string {
    return this.format(iso, {
      month: 'short',
      day: 'numeric',
      hour: 'numeric',
      minute: '2-digit',
      second: '2-digit',
    });
  }

  private fullTime(iso: string): string {
    return this.format(iso, { dateStyle: 'medium', timeStyle: 'medium' });
  }

  /** "14:30" today; the date as well when the expiry is another day. */
  private untilTime(iso: string): string {
    const at = new Date(iso);
    return at.toDateString() === new Date().toDateString()
      ? this.i18n.formatTime(iso)
      : this.i18n.formatDateTime(iso);
  }

  private format(iso: string, options: Intl.DateTimeFormatOptions): string {
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
      return '';
    }
    return new Intl.DateTimeFormat(this.i18n.locale(), options).format(date);
  }
}

function sameFilters(a: LogFilters, b: LogFilters): boolean {
  return (
    a.time === b.time &&
    a.level === b.level &&
    a.area === b.area &&
    a.q.trim() === b.q.trim() &&
    a.correlationId === b.correlationId
  );
}
