import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { DateTimePipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import {
  DeliveryFailure,
  DestinationKind,
  NotificationSettings,
  SetDestinationRequest,
  TestResult,
  UpdateNotificationSettingsRequest,
} from '../data/notifications.models';

const FAILURE_KEY: Readonly<Record<DeliveryFailure, MessageKey>> = {
  ADDRESS_REFUSED: 'notifications.failure.ADDRESS_REFUSED',
  UNREACHABLE: 'notifications.failure.UNREACHABLE',
  REJECTED: 'notifications.failure.REJECTED',
  KEY_UNAVAILABLE: 'notifications.failure.KEY_UNAVAILABLE',
};

/** A failure's sentence; `REJECTED` names the status the server answered with. */
export function failureKey(failure: DeliveryFailure): MessageKey {
  return FAILURE_KEY[failure];
}

/**
 * A member's own notifications (docs/features/notifications.md): where they go, which alerts, and
 * what a message may say. Presentational: inputs in, outputs out.
 *
 * The saved destination is shown as the server describes it, its kind and host only. The form
 * never holds a saved URL, topic or token, because the client is never given one: changing the
 * destination means typing it again, with the saved token kept only on request.
 */
@Component({
  selector: 'app-notification-settings',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    DateTimePipe,
    ErrorAlertComponent,
    FieldErrorComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './notification-settings.component.html',
  styles: `
    p {
      margin: 0;
    }
    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }
    .choices {
      display: grid;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      border: 0;
    }
    .choice {
      display: flex;
      align-items: flex-start;
      gap: var(--space-2);
    }
    .choice input {
      margin-block-start: var(--space-1);
    }
    .warning {
      color: var(--color-text);
    }
  `,
})
export class NotificationSettingsComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly settings = input.required<NotificationSettings>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /** What just happened, said once: saved, removed. */
  readonly notice = input<MessageKey | null>(null);
  readonly testResult = input<TestResult | null>(null);

  readonly destinationSaved = output<SetDestinationRequest>();
  readonly destinationRemoved = output<void>();
  readonly alertsSaved = output<UpdateNotificationSettingsRequest>();
  readonly testRequested = output<void>();

  /** Whether the destination form is open: always without one, on request with one. */
  protected readonly changing = signal(false);
  protected readonly editing = computed(
    () => this.settings().destination === null || this.changing(),
  );

  readonly destination = this.fb.group({
    kind: this.fb.control<DestinationKind>('NTFY'),
    serverUrl: ['', [Validators.maxLength(2048)]],
    topic: ['', [Validators.maxLength(64), Validators.pattern(/^[A-Za-z0-9_-]*$/)]],
    token: ['', [Validators.maxLength(256), Validators.pattern(/^[!-~]*$/)]],
    keepToken: [true],
    webhookUrl: ['', [Validators.maxLength(2048)]],
  });

  readonly alerts = this.fb.group({
    billsDue: [false],
    debtPaymentsDue: [false],
    bankSync: [false],
    systemHealth: [false],
    leadDays: [1],
    includeDetails: [false],
  });

  protected readonly kind = toSignal(this.destination.controls.kind.valueChanges, {
    initialValue: 'NTFY' as DestinationKind,
  });

  /** A saved ntfy token can be kept: only for ntfy, and the server checks the host too. */
  protected readonly tokenKeepable = computed(() => {
    const saved = this.settings().destination;
    return saved !== null && saved.kind === 'NTFY' && saved.tokenSaved && this.kind() === 'NTFY';
  });

  protected readonly destinationLine = computed<MessageKey | null>(() => {
    const saved = this.settings().destination;
    if (saved === null) {
      return null;
    }
    if (saved.kind === 'WEBHOOK') {
      return 'notifications.sendingWebhook';
    }
    return saved.tokenSaved ? 'notifications.sendingNtfyToken' : 'notifications.sendingNtfy';
  });

  /** The listed home-network hosts as one line, or null when there are none. */
  protected readonly lanHostList = computed(() => {
    const hosts = this.settings().lanHosts ?? [];
    return hosts.length === 0 ? null : hosts.join(', ');
  });

  protected readonly lastFailureKey = computed(() => {
    const failure = this.settings().lastFailure;
    return failure ? failureKey(failure) : null;
  });

  protected readonly testFailureKey = computed(() => {
    const failure = this.testResult()?.failure;
    return failure ? failureKey(failure) : null;
  });

  /** The last failure is newer than the last success, so it is what stands. */
  protected readonly failing = computed(() => {
    const { lastFailureAt, lastSuccessAt } = this.settings();
    return lastFailureAt !== null && (lastSuccessAt === null || lastFailureAt > lastSuccessAt);
  });

  constructor() {
    effect(() => {
      const current = this.settings();
      this.alerts.reset({
        billsDue: current.billsDue,
        debtPaymentsDue: current.debtPaymentsDue,
        bankSync: current.bankSync,
        systemHealth: current.systemHealth,
        leadDays: current.leadDays,
        includeDetails: current.includeDetails,
      });
    });
    // A saved destination closes the form; its typed values are dropped, never kept around.
    effect(() => {
      if (this.settings().destination !== null) {
        this.changing.set(false);
        this.clearDestinationForm(this.settings().destination?.kind ?? 'NTFY');
      }
    });
  }

  protected change(): void {
    this.clearDestinationForm(this.settings().destination?.kind ?? 'NTFY');
    this.changing.set(true);
  }

  protected cancel(): void {
    this.clearDestinationForm(this.settings().destination?.kind ?? 'NTFY');
    this.changing.set(false);
  }

  protected submitDestination(): void {
    if (this.busy()) {
      return;
    }
    const value = this.destination.getRawValue();
    const required =
      value.kind === 'NTFY'
        ? [this.destination.controls.serverUrl, this.destination.controls.topic]
        : [this.destination.controls.webhookUrl];
    for (const control of required) {
      if (!control.value.trim()) {
        control.setErrors({ required: true });
      }
    }
    if (this.destination.invalid) {
      this.destination.markAllAsTouched();
      return;
    }
    const request: SetDestinationRequest =
      value.kind === 'NTFY'
        ? {
            kind: 'NTFY',
            serverUrl: value.serverUrl.trim(),
            topic: value.topic.trim(),
            ...(value.token ? { token: value.token } : {}),
            ...(!value.token && this.tokenKeepable() && value.keepToken ? { keepToken: true } : {}),
          }
        : { kind: 'WEBHOOK', webhookUrl: value.webhookUrl.trim() };
    this.destinationSaved.emit(request);
  }

  protected submitAlerts(): void {
    if (this.busy()) {
      return;
    }
    const value = this.alerts.getRawValue();
    this.alertsSaved.emit({
      billsDue: value.billsDue,
      debtPaymentsDue: value.debtPaymentsDue,
      bankSync: value.bankSync,
      ...(this.settings().systemHealthOffered ? { systemHealth: value.systemHealth } : {}),
      leadDays: Number(value.leadDays),
      includeDetails: value.includeDetails,
      version: this.settings().version,
    });
  }

  private clearDestinationForm(kind: DestinationKind): void {
    this.destination.reset({
      kind,
      serverUrl: '',
      topic: '',
      token: '',
      keepToken: true,
      webhookUrl: '',
    });
  }
}
