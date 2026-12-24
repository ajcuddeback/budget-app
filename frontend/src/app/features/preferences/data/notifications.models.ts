/** Where a member's notifications go (docs/features/notifications.md rule 5). */
export type DestinationKind = 'NTFY' | 'WEBHOOK';

/** Why the last send failed, as coarsely as is still useful. */
export type DeliveryFailure = 'ADDRESS_REFUSED' | 'UNREACHABLE' | 'REJECTED' | 'KEY_UNAVAILABLE';

/**
 * The saved destination as the server describes it: **never the URL, topic or token**, only the
 * kind, the host (and port) and whether a token is saved (ADR-0074).
 */
export interface NotificationDestination {
  kind: DestinationKind;
  host: string;
  tokenSaved: boolean;
}

/** `GET /api/notification-settings`. */
export interface NotificationSettings {
  /** The administrator has switched notifications on and the instance key is set. */
  available: boolean;
  instanceEnabled: boolean;
  keyConfigured: boolean;
  /** The hosts on the home network a destination may name, as the administrator lists them. */
  lanHosts: string[];
  destination: NotificationDestination | null;
  billsDue: boolean;
  debtPaymentsDue: boolean;
  bankSync: boolean;
  systemHealth: boolean;
  /** The caller is the instance administrator, so System health alerts are theirs to choose. */
  systemHealthOffered: boolean;
  leadDays: number;
  includeDetails: boolean;
  lastSuccessAt: string | null;
  lastFailureAt: string | null;
  lastFailure: DeliveryFailure | null;
  lastFailureStatus: number | null;
  retryAfter: string | null;
  version: number;
}

/** `PATCH /api/notification-settings`: absent fields are left as they are. */
export interface UpdateNotificationSettingsRequest {
  billsDue?: boolean;
  debtPaymentsDue?: boolean;
  bankSync?: boolean;
  systemHealth?: boolean;
  leadDays?: number;
  includeDetails?: boolean;
  version: number;
}

/** `PUT /api/notification-settings/destination`. Replaces whatever was saved. */
export interface SetDestinationRequest {
  kind: DestinationKind;
  serverUrl?: string;
  topic?: string;
  token?: string;
  /** Keep the saved token; the server allows it only for the same host and port. */
  keepToken?: boolean;
  webhookUrl?: string;
}

/** `POST /api/notification-settings/test`. */
export interface TestResult {
  delivered: boolean;
  failure: DeliveryFailure | null;
  status: number | null;
}
