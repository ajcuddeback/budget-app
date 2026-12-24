import 'package:budget_owl/core/json/json.dart';

/// Where a member's notifications go (docs/features/notifications.md rule 5).
enum DestinationKind { ntfy, webhook }

/// The saved destination as the server describes it: **never the URL, topic or token**, only the
/// kind, the host (and port) and whether a token is saved (ADR-0074).
final class NotificationDestination {
  const NotificationDestination({required this.kind, required this.host, required this.tokenSaved});

  factory NotificationDestination.fromJson(JsonMap json) => NotificationDestination(
    kind: json.string('kind') == 'WEBHOOK' ? DestinationKind.webhook : DestinationKind.ntfy,
    host: json.string('host'),
    tokenSaved: json.boolean('tokenSaved'),
  );

  final DestinationKind kind;
  final String host;
  final bool tokenSaved;
}

/// `GET /api/notification-settings`: the signed-in member's own.
final class NotificationSettings {
  const NotificationSettings({
    required this.available,
    required this.instanceEnabled,
    required this.keyConfigured,
    required this.lanHosts,
    required this.destination,
    required this.billsDue,
    required this.debtPaymentsDue,
    required this.bankSync,
    required this.systemHealth,
    required this.systemHealthOffered,
    required this.leadDays,
    required this.includeDetails,
    required this.lastSuccessAt,
    required this.lastFailureAt,
    required this.lastFailure,
    required this.lastFailureStatus,
    required this.retryAfter,
    required this.version,
  });

  factory NotificationSettings.fromJson(JsonMap json) {
    final destination = json.objectOrNull('destination');
    return NotificationSettings(
      available: json.boolean('available'),
      instanceEnabled: json.boolean('instanceEnabled'),
      keyConfigured: json.boolean('keyConfigured'),
      lanHosts: json.containsKey('lanHosts') ? json.strings('lanHosts') : const [],
      destination: destination == null ? null : NotificationDestination.fromJson(destination),
      billsDue: json.boolean('billsDue'),
      debtPaymentsDue: json.boolean('debtPaymentsDue'),
      bankSync: json.boolean('bankSync'),
      systemHealth: json.boolean('systemHealth'),
      systemHealthOffered: json.boolean('systemHealthOffered'),
      leadDays: json.integer('leadDays'),
      includeDetails: json.boolean('includeDetails'),
      lastSuccessAt: _instant(json.stringOrNull('lastSuccessAt')),
      lastFailureAt: _instant(json.stringOrNull('lastFailureAt')),
      lastFailure: json.stringOrNull('lastFailure'),
      lastFailureStatus: json['lastFailureStatus'] == null
          ? null
          : json.integer('lastFailureStatus'),
      retryAfter: _instant(json.stringOrNull('retryAfter')),
      version: json.integer('version'),
    );
  }

  /// The administrator has switched notifications on and the instance key is set.
  final bool available;
  final bool instanceEnabled;
  final bool keyConfigured;

  /// The hosts on the home network a destination may name, as the administrator lists them.
  final List<String> lanHosts;
  final NotificationDestination? destination;
  final bool billsDue;
  final bool debtPaymentsDue;
  final bool bankSync;
  final bool systemHealth;

  /// The caller is the instance administrator, so System health alerts are theirs to choose.
  final bool systemHealthOffered;
  final int leadDays;
  final bool includeDetails;
  final DateTime? lastSuccessAt;
  final DateTime? lastFailureAt;

  /// `ADDRESS_REFUSED`, `UNREACHABLE`, `REJECTED` or `KEY_UNAVAILABLE`.
  final String? lastFailure;
  final int? lastFailureStatus;
  final DateTime? retryAfter;
  final int version;

  /// The last failure is newer than the last success, so it is what stands.
  bool get failing {
    final failed = lastFailureAt;
    if (failed == null) return false;
    final succeeded = lastSuccessAt;
    return succeeded == null || failed.isAfter(succeeded);
  }
}

/// `POST /api/notification-settings/test`.
final class TestResult {
  const TestResult({required this.delivered, this.failure, this.status});

  factory TestResult.fromJson(JsonMap json) => TestResult(
    delivered: json.boolean('delivered'),
    failure: json.stringOrNull('failure'),
    status: json['status'] == null ? null : json.integer('status'),
  );

  final bool delivered;
  final String? failure;
  final int? status;
}

DateTime? _instant(String? text) => text == null ? null : DateTime.tryParse(text);
