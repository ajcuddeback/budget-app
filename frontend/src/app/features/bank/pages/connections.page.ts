import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { BankConnectionCardComponent } from '../components/connection-card.component';
import { BankTokenFormComponent } from '../components/token-form.component';
import { BankConnection, BankLink, BankStatus } from '../data/bank.models';
import { BankService } from '../data/bank.service';

interface Pending {
  kind: 'disconnect' | 'resume' | 'takeover';
  connection: BankConnection;
}

interface Said {
  key: MessageKey;
  params?: MessageParams;
}

const NOTICE_LINES: readonly MessageKey[] = [
  'bank.notice.own',
  'bank.notice.secure',
  'bank.notice.readOnly',
  'bank.notice.makers',
  'bank.notice.everyone',
];

/** Bank connections: turning it on, connecting, and each connection's state (rules 1 to 6). */
@Component({
  selector: 'app-bank-connections-page',
  imports: [
    RouterLink,
    ReactiveFormsModule,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    BankConnectionCardComponent,
    BankTokenFormComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './connections.page.html',
  styleUrl: './connections.page.css',
})
export class BankConnectionsPage {
  private readonly service = inject(BankService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);

  protected readonly noticeLines = NOTICE_LINES;

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  protected readonly oldServer = signal(false);
  protected readonly status = signal<BankStatus | null>(null);
  protected readonly connections = signal<readonly BankConnection[]>([]);

  protected readonly isOwner = this.auth.isOwner;
  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly accepted = new FormControl(false, {
    nonNullable: true,
    validators: [Validators.requiredTrue],
  });
  protected readonly acknowledging = signal(false);
  protected readonly acknowledgeError = signal<ApiError | null>(null);

  /** The add form is open beside existing connections. With none, it is always there. */
  protected readonly adding = signal(false);
  protected readonly connecting = signal(false);
  protected readonly connectError = signal<ApiError | null>(null);
  /** The connection whose reconnect form is open. */
  protected readonly reconnectingId = signal<string | null>(null);

  protected readonly busyId = signal<string | null>(null);
  protected readonly syncingId = signal<string | null>(null);
  protected readonly actionError = signal<{ id: string; error: ApiError } | null>(null);
  private readonly waits = signal<Readonly<Record<string, number>>>({});
  protected readonly pending = signal<Pending | null>(null);
  protected readonly notice = signal<Said | null>(null);
  private readonly timers = new Set<ReturnType<typeof setTimeout>>();

  protected readonly confirmText = computed(() => {
    const asked = this.pending();
    if (!asked) {
      return null;
    }
    const t = (key: MessageKey) => this.i18n.t(key);
    switch (asked.kind) {
      case 'disconnect':
        return {
          heading: t('bank.disconnectHeading'),
          message: t('bank.disconnectMessage'),
          action: t('bank.disconnect'),
          tone: 'destructive' as const,
        };
      case 'resume':
        return {
          heading: t('bank.resumeHeading'),
          message: t('bank.resumeMessage'),
          action: t('bank.resume'),
          tone: 'ordinary' as const,
        };
      case 'takeover':
        return {
          heading: t('bank.takeoverHeading'),
          message: t('bank.takeoverMessage'),
          action: t('bank.reconnect'),
          tone: 'ordinary' as const,
        };
    }
  });

  constructor() {
    const params = inject(ActivatedRoute).snapshot.queryParamMap;
    if (params.get('saved') === '1') {
      const left = Number(params.get('notMoved') ?? '0');
      this.notice.set(
        left > 0 ? { key: 'bank.savedNotMoved', params: { count: left } } : { key: 'bank.saved' },
      );
    }
    inject(DestroyRef).onDestroy(() => this.timers.forEach(clearTimeout));
    void this.load();
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      await this.read();
    } catch (thrown) {
      const error = asApiError(thrown);
      if (isOldServer(error)) {
        this.oldServer.set(true);
      } else if (error.status === 403) {
        this.noHousehold.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }

  private async read(): Promise<void> {
    const [status, page] = await Promise.all([
      firstValueFrom(this.service.status()),
      firstValueFrom(this.service.connections()),
    ]);
    this.status.set(status);
    this.connections.set(page.content);
  }

  /** After a write: what the server now says. A failed re-read leaves the screen as it was. */
  private async reread(): Promise<void> {
    try {
      await this.read();
    } catch {
      // The next visit reads it again.
    }
  }

  protected async acknowledge(): Promise<void> {
    if (this.accepted.invalid || this.acknowledging()) {
      this.accepted.markAsTouched();
      return;
    }
    this.acknowledging.set(true);
    this.acknowledgeError.set(null);
    try {
      this.status.set(await firstValueFrom(this.service.acknowledge()));
    } catch (thrown) {
      this.acknowledgeError.set(asApiError(thrown));
    } finally {
      this.acknowledging.set(false);
    }
  }

  protected async connect(token: string): Promise<void> {
    this.connecting.set(true);
    this.connectError.set(null);
    this.notice.set(null);
    try {
      const made = await firstValueFrom(this.service.connect(token));
      // Connecting changes nothing: the next step is choosing what to link (rule 6).
      await this.router.navigate(['/bank-connections', made.id, 'accounts']);
    } catch (thrown) {
      this.connectError.set(asApiError(thrown));
    } finally {
      this.connecting.set(false);
    }
  }

  protected toggleReconnect(connection: BankConnection): void {
    this.connectError.set(null);
    if (this.reconnectingId() === connection.id) {
      this.reconnectingId.set(null);
    } else if (connection.mine) {
      this.reconnectingId.set(connection.id);
    } else {
      // Their token is replaced by this owner's: say so before the field opens.
      this.pending.set({ kind: 'takeover', connection });
    }
  }

  protected closeReconnect(): void {
    this.reconnectingId.set(null);
    this.connectError.set(null);
  }

  protected async reconnect(connection: BankConnection, token: string): Promise<void> {
    this.connecting.set(true);
    this.connectError.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(this.service.reconnect(connection.id, token));
      this.reconnectingId.set(null);
      this.notice.set({ key: 'bank.reconnected' });
      await this.reread();
    } catch (thrown) {
      this.connectError.set(asApiError(thrown));
    } finally {
      this.connecting.set(false);
    }
  }

  protected async sync(connection: BankConnection): Promise<void> {
    this.busyId.set(connection.id);
    this.syncingId.set(connection.id);
    this.actionError.set(null);
    this.notice.set(null);
    try {
      const after = await firstValueFrom(this.service.sync(connection.id));
      this.replace(after);
      if (after.status === 'OK') {
        this.notice.set({ key: 'bank.synced.done' });
      }
      await this.reread();
    } catch (thrown) {
      const error = asApiError(thrown);
      this.actionError.set({ id: connection.id, error });
      if (error.status === 429 && error.retryAfterSeconds !== null) {
        this.holdSync(connection.id, error.retryAfterSeconds);
      }
      await this.reread();
    } finally {
      this.busyId.set(null);
      this.syncingId.set(null);
    }
  }

  private holdSync(id: string, seconds: number): void {
    this.waits.update((all) => ({ ...all, [id]: seconds }));
    const timer = setTimeout(() => {
      this.timers.delete(timer);
      this.waits.update((all) => Object.fromEntries(Object.entries(all).filter(([k]) => k !== id)));
    }, seconds * 1000);
    this.timers.add(timer);
  }

  protected retryIn(id: string): string | null {
    const seconds = this.waits()[id];
    return seconds === undefined ? null : this.i18n.duration(seconds);
  }

  protected errorFor(id: string): ApiError | null {
    const failed = this.actionError();
    return failed?.id === id ? failed.error : null;
  }

  protected async dismiss(connection: BankConnection, link: BankLink): Promise<void> {
    this.busyId.set(connection.id);
    this.actionError.set(null);
    try {
      await firstValueFrom(this.service.dismissUnreadable(link.id));
      await this.reread();
    } catch (thrown) {
      this.actionError.set({ id: connection.id, error: asApiError(thrown) });
    } finally {
      this.busyId.set(null);
    }
  }

  protected ask(kind: Pending['kind'], connection: BankConnection): void {
    this.actionError.set(null);
    this.notice.set(null);
    this.pending.set({ kind, connection });
  }

  protected cancelPending(): void {
    this.pending.set(null);
  }

  protected async confirmPending(): Promise<void> {
    const asked = this.pending();
    if (!asked) {
      return;
    }
    const { kind, connection } = asked;
    if (kind === 'takeover') {
      this.pending.set(null);
      this.reconnectingId.set(connection.id);
      return;
    }
    this.busyId.set(connection.id);
    try {
      if (kind === 'disconnect') {
        await firstValueFrom(this.service.disconnect(connection.id));
        this.connections.update((all) => all.filter((one) => one.id !== connection.id));
        this.notice.set({ key: 'bank.disconnected' });
      } else {
        this.replace(await firstValueFrom(this.service.resume(connection.id)));
        this.notice.set({ key: 'bank.resumed' });
      }
      this.pending.set(null);
      await this.reread();
    } catch (thrown) {
      this.pending.set(null);
      this.actionError.set({ id: connection.id, error: asApiError(thrown) });
    } finally {
      this.busyId.set(null);
    }
  }

  private replace(after: BankConnection): void {
    this.connections.update((all) => all.map((one) => (one.id === after.id ? after : one)));
  }
}
