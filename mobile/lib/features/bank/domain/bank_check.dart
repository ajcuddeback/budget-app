import 'package:budget_owl/core/json/json.dart';

/// When Nightjar Budget last reached the bank behind a figure, and whether it is failing to now
/// (#174, bank-connections.md rule 33b). A bank-valued investment's `bankCheck`; an account's
/// `bank` object carries the same two facts as `lastSyncedAt` and `checkFailing`.
final class BankCheck {
  const BankCheck({required this.failing, this.checkedAt});

  factory BankCheck.fromJson(JsonMap json) {
    final at = json.stringOrNull('checkedAt');
    return BankCheck(
      checkedAt: at == null ? null : DateTime.parse(at),
      failing: json.booleanOr('failing', fallback: false),
    );
  }

  /// The connection's last successful sync; null before the first.
  final DateTime? checkedAt;

  /// The last try failed, the connection is stopped, or two scheduled checks passed unanswered.
  final bool failing;
}
