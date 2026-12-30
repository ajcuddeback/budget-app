import 'package:nightjar/features/accounts/data/accounts.dart';

/// The web's `sync-summary.ts`: the one quiet line under the Transactions header (transactions.md,
/// *Last sync line*, 0.9.1). It reads only what each linked account's `bank` already says (rules
/// 33b and 33f), so it never disagrees with the account's own lines.

/// Which sentence the line says, the first that applies.
enum SyncSaid {
  /// "Couldn't reach Riverbank since Dec 27." ([SyncSummary.at] is the last good check).
  failing,

  /// "Couldn't reach Riverbank yet."
  failingNever,

  /// "CITI hasn't sent anything new since Dec 25." ([SyncSummary.at] is the oldest quiet date).
  quiet,

  /// "Synced today at 4:01 AM · CITI, Riverbank" or on another day ([SyncSummary.at], the newest).
  synced,

  /// "Not synced yet · CITI".
  never,
}

final class SyncSummary {
  const SyncSummary({required this.said, required this.banks, this.at});

  final SyncSaid said;

  /// Each bank once, in account order; null for the accounts whose bank gave no name.
  final List<String?> banks;
  final DateTime? at;

  /// A bank is behind: drawn in the warning tone, with the way to Bank connections.
  bool get stale =>
      said == SyncSaid.failing || said == SyncSaid.failingNever || said == SyncSaid.quiet;
}

/// Null when no open account is linked, so a household without bank sync sees nothing.
SyncSummary? syncSummary(List<Account> accounts) {
  final linked = [
    for (final a in accounts)
      if (!a.archived && a.bank != null) a,
  ];
  if (linked.isEmpty) return null;
  final failing = [
    for (final a in linked)
      if (a.bank!.checkFailing) a,
  ];
  if (failing.isNotEmpty) {
    final since = _oldest([for (final a in failing) a.bank!.lastSyncedAt]);
    return SyncSummary(
      said: since == null ? SyncSaid.failingNever : SyncSaid.failing,
      banks: _names(failing),
      at: since,
    );
  }
  final quiet = [
    for (final a in linked)
      if (a.bank!.quietSince != null) a,
  ];
  if (quiet.isNotEmpty) {
    return SyncSummary(
      said: SyncSaid.quiet,
      banks: _names(quiet),
      at: _oldest([for (final a in quiet) a.bank!.quietSince]),
    );
  }
  DateTime? newest;
  for (final a in linked) {
    final at = a.bank!.lastSyncedAt;
    if (at != null && (newest == null || at.isAfter(newest))) newest = at;
  }
  return SyncSummary(
    said: newest == null ? SyncSaid.never : SyncSaid.synced,
    banks: _names(linked),
    at: newest,
  );
}

List<String?> _names(List<Account> accounts) {
  final names = <String?>[];
  for (final a in accounts) {
    final raw = a.bank?.bankName?.trim();
    final name = raw == null || raw.isEmpty ? null : raw;
    if (!names.contains(name)) names.add(name);
  }
  return names;
}

DateTime? _oldest(List<DateTime?> instants) {
  DateTime? oldest;
  for (final at in instants) {
    if (at != null && (oldest == null || at.isBefore(oldest))) oldest = at;
  }
  return oldest;
}
