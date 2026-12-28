import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';

/// The one status line under a linked account's bank figures (bank-connections.md rule 33g, #184),
/// the web's `bank-status.ts`. The first that applies: the bank has gone quiet; new rows; rows
/// left out by sync-from; pending charges with nothing new; else nothing. Every field it reads is
/// absent from a server a release behind, and then it is [StatusNone].
sealed class AccountBankStatus {
  const AccountBankStatus();
}

/// Rule 33f: nothing newer from the bank since [since].
final class StatusQuiet extends AccountBankStatus {
  const StatusQuiet({required this.bankName, required this.since});

  /// The bank's own name, or null for "Your bank".
  final String? bankName;
  final DateTime since;
}

/// Rule 33d: [count] rows New to this member; [buried] when one sits below rows already there.
final class StatusNew extends AccountBankStatus {
  const StatusNew({
    required this.count,
    required this.buried,
    required this.earliest,
    required this.latest,
  });

  final int count;
  final bool buried;
  final CalendarDate earliest;
  final CalendarDate latest;
}

/// Rule 33e: [count] rows dated before [syncFrom] were left out.
final class StatusLeftOut extends AccountBankStatus {
  const StatusLeftOut({required this.count, required this.syncFrom});

  final int count;
  final CalendarDate syncFrom;
}

/// Rule 18d: [count] charges pending at the bank, and nothing new.
final class StatusPending extends AccountBankStatus {
  const StatusPending(this.count);

  final int count;
}

final class StatusNone extends AccountBankStatus {
  const StatusNone();
}

AccountBankStatus bankStatusOf(AccountBank bank) {
  if (bank.quietSince case final DateTime since) {
    final name = bank.bankName?.trim();
    return StatusQuiet(bankName: name == null || name.isEmpty ? null : name, since: since);
  }
  if (bank.newRows case final rows? when rows.count > 0) {
    return StatusNew(
      count: rows.count,
      buried: rows.buried,
      earliest: rows.earliest,
      latest: rows.latest,
    );
  }
  if (bank.syncFrom case final CalendarDate from when bank.leftOutRows > 0) {
    return StatusLeftOut(count: bank.leftOutRows, syncFrom: from);
  }
  if (bank.pendingCount > 0) return StatusPending(bank.pendingCount);
  return const StatusNone();
}
