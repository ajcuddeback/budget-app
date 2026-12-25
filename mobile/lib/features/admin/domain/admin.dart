import 'package:budget_owl/core/json/json.dart';

/// The instance an operator runs: who may sign in, and how (admin-console.md).
///
/// **No financial data lives in any of these shapes** — not a balance, not a count of
/// transactions (ADR-0026). `AdminResponses.java` is the contract they mirror.

/// `GET /api/admin/instance`: "is my server alright".
final class InstanceInfo {
  const InstanceInfo({
    required this.version,
    required this.administratorName,
    required this.administratorEmail,
    required this.accountCount,
    this.setupCompletedAt,
  });

  factory InstanceInfo.fromJson(JsonMap json) => InstanceInfo(
    version: json.string('version'),
    setupCompletedAt: _instant(json.stringOrNull('setupCompletedAt')),
    administratorName: json.string('administratorName'),
    administratorEmail: json.string('administratorEmail'),
    accountCount: json.integer('accountCount'),
  );

  final String version;

  /// Null on an instance whose row predates the column: "Not recorded", never a blank.
  final DateTime? setupCompletedAt;
  final String administratorName;
  final String administratorEmail;

  /// A count of people, never of their money.
  final int accountCount;
}

/// `GET /api/admin/settings`.
///
/// **There is no client-secret field, and there must never be one.** The API returns the secret to
/// nobody, including the administrator who typed it; [oidcClientSecretSet] is the only thing said
/// about it.
final class InstanceSettings {
  const InstanceSettings({
    required this.registrationOpen,
    required this.passwordLoginEnabled,
    required this.passwordLoginLocked,
    required this.oidcEnabled,
    required this.oidcClientSecretSet,
    required this.oidcProvisioningEnabled,
    required this.version,
    this.oidcIssuerUri,
    this.oidcClientId,
    this.oidcOwnerLoginAt,
    this.metalPricesEnabled,
    this.metalPricesSource,
    this.securityPricesEnabled,
    this.securityPricesConfigured = false,
    this.securityPricesSource,
    this.housePriceIndexEnabled,
    this.housePriceIndexSource,
    this.housePriceIndexLoadedAt,
    this.vinLookupEnabled,
    this.vinLookupSource,
    this.notificationsEnabled,
    this.notificationsLanHosts = const [],
    this.notificationsConfigured = false,
    this.calendarFeedsEnabled,
    this.bankConnectionsEnabled,
    this.bankConnectionsConfigured = false,
    this.bankConnectionsWarnings = const [],
    this.hasTimeZone = false,
    this.timeZone,
  });

  factory InstanceSettings.fromJson(JsonMap json) => InstanceSettings(
    hasTimeZone: json.containsKey('timeZone'),
    timeZone: json.stringOrNull('timeZone'),
    metalPricesEnabled: json['metalPricesEnabled'] == null
        ? null
        : json.boolean('metalPricesEnabled'),
    metalPricesSource: json.stringOrNull('metalPricesSource'),
    securityPricesEnabled: json['securityPricesEnabled'] == null
        ? null
        : json.boolean('securityPricesEnabled'),
    securityPricesConfigured: json.booleanOr('securityPricesConfigured', fallback: false),
    securityPricesSource: json.stringOrNull('securityPricesSource'),
    housePriceIndexEnabled: json['housePriceIndexEnabled'] == null
        ? null
        : json.boolean('housePriceIndexEnabled'),
    housePriceIndexSource: json.stringOrNull('housePriceIndexSource'),
    housePriceIndexLoadedAt: _instant(json.stringOrNull('housePriceIndexLoadedAt')),
    vinLookupEnabled: json['vinLookupEnabled'] == null ? null : json.boolean('vinLookupEnabled'),
    vinLookupSource: json.stringOrNull('vinLookupSource'),
    notificationsEnabled: json['notificationsEnabled'] == null
        ? null
        : json.boolean('notificationsEnabled'),
    notificationsLanHosts: json.containsKey('notificationsLanHosts')
        ? json.strings('notificationsLanHosts')
        : const [],
    notificationsConfigured: json.booleanOr('notificationsConfigured', fallback: false),
    calendarFeedsEnabled: json['calendarFeedsEnabled'] == null
        ? null
        : json.boolean('calendarFeedsEnabled'),
    bankConnectionsEnabled: json['bankConnectionsEnabled'] == null
        ? null
        : json.boolean('bankConnectionsEnabled'),
    bankConnectionsConfigured: json.booleanOr('bankConnectionsConfigured', fallback: false),
    bankConnectionsWarnings: json.containsKey('bankConnectionsWarnings')
        ? json.strings('bankConnectionsWarnings')
        : const [],
    registrationOpen: json.boolean('registrationOpen'),
    passwordLoginEnabled: json.boolean('passwordLoginEnabled'),
    passwordLoginLocked: json.boolean('passwordLoginLocked'),
    oidcEnabled: json.boolean('oidcEnabled'),
    oidcIssuerUri: json.stringOrNull('oidcIssuerUri'),
    oidcClientId: json.stringOrNull('oidcClientId'),
    oidcClientSecretSet: json.boolean('oidcClientSecretSet'),
    oidcProvisioningEnabled: json.boolean('oidcProvisioningEnabled'),
    oidcOwnerLoginAt: _instant(json.stringOrNull('oidcOwnerLoginAt')),
    version: json.integer('version'),
  );

  final bool registrationOpen;
  final bool passwordLoginEnabled;

  /// Password sign-in cannot be turned off yet: no `OWNER` has proved the other route works. The
  /// console states the rule instead of offering a switch that answers `409`.
  final bool passwordLoginLocked;
  final bool oidcEnabled;
  final String? oidcIssuerUri;
  final String? oidcClientId;

  /// Whether a secret is configured. Never what it is.
  final bool oidcClientSecretSet;
  final bool oidcProvisioningEnabled;

  /// When an `OWNER` last signed in through the provider. Null is never.
  final DateTime? oidcOwnerLoginAt;

  /// Live metal prices (ADR-0050). Null from a server a release behind, which gets no switch.
  final bool? metalPricesEnabled;

  /// The host the server would ask, from its environment.
  final String? metalPricesSource;

  /// Investment prices (ADR-0071). Null from a server a release behind, which gets no switch.
  final bool? securityPricesEnabled;

  /// Whether the self-hoster has set a key. Never the key.
  final bool securityPricesConfigured;

  /// The host the server would ask for closing prices.
  final String? securityPricesSource;

  /// The house price index (ADR-0072). Null from a server a release behind, which gets no switch.
  final bool? housePriceIndexEnabled;

  /// The host the server downloads the index from.
  final String? housePriceIndexSource;

  /// When the index was last stored; null for never.
  final DateTime? housePriceIndexLoadedAt;

  /// VIN lookup (ADR-0073). Null from a server a release behind, which gets no switch.
  final bool? vinLookupEnabled;

  /// The host a VIN would be sent to, from the server's environment.
  final String? vinLookupSource;

  /// Notifications to members' own ntfy topics and webhooks (ADR-0074). Null from a server a
  /// release behind, which gets no switch.
  final bool? notificationsEnabled;

  /// The hosts on the home network a destination may name, exact `host` or `host:port`, at most
  /// ten. Only these may be reached on a private address, or over http.
  final List<String> notificationsLanHosts;

  /// Whether the instance key that seals destinations is set. Never the key.
  final bool notificationsConfigured;

  /// Calendar links (ADR-0075). Null from a server a release behind, which gets no switch.
  final bool? calendarFeedsEnabled;

  /// Bank connections (ADR-0077). Null from a server older than 0.8.0, which gets no switch.
  final bool? bankConnectionsEnabled;

  /// Whether the server has a usable connections key. Never the key.
  final bool bankConnectionsConfigured;

  /// What is wrong with the key, if anything: `STORED_UNREADABLE`, `FILE_UNUSED` (ADR-0077).
  final List<String> bankConnectionsWarnings;

  /// Whether the server sends a time zone at all. A server a release behind does not, and gets no
  /// row; a server that does and has none chosen sends `null`, which reads as UTC.
  final bool hasTimeZone;

  /// The instance's IANA zone (ADR-0053), or null while none has been chosen.
  final String? timeZone;

  /// Sent back on every write: optimistic locking only works if the caller says what it read.
  final int version;

  /// The password switch is offered when the lockout does not apply — and also when password
  /// sign-in is somehow already off, so turning it back on is never unreachable from here.
  bool get offerPasswordSwitch => !passwordLoginLocked || !passwordLoginEnabled;
}

/// One account that can sign in. Read-only in this slice.
final class AdminAccount {
  const AdminAccount({
    required this.id,
    required this.email,
    required this.displayName,
    required this.status,
    required this.instanceAdmin,
    required this.createdAt,
  });

  factory AdminAccount.fromJson(JsonMap json) => AdminAccount(
    id: json.string('id'),
    email: json.string('email'),
    displayName: json.string('displayName'),
    status: json.string('status'),
    instanceAdmin: json.boolean('instanceAdmin'),
    createdAt: DateTime.parse(json.string('createdAt')),
  );

  final String id;
  final String email;
  final String displayName;

  /// `ACTIVE` or `DISABLED` — kept as the wire word, so a status a newer server adds is shown as
  /// "Unknown status" rather than failing the whole list.
  final String status;

  /// Exactly one account is the administrator (ADR-0029). Not a household role.
  final bool instanceAdmin;
  final DateTime createdAt;
}

DateTime? _instant(String? wire) => wire == null ? null : DateTime.parse(wire);
