import 'package:flutter_test/flutter_test.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bank/domain/sync_summary.dart';

/// The web's `sync-summary.spec.ts`, case for case: the Transactions header's last sync line.
void main() {
  Account account(String id, {AccountBank? bank, bool archived = false}) => Account(
    id: id,
    name: id,
    type: 'CHECKING',
    currency: 'USD',
    balance: Money.fromWire('0', 'USD'),
    archived: archived,
    version: 0,
    bank: bank,
  );

  AccountBank bank({String? name, String? synced, bool failing = false, String? quiet}) =>
      AccountBank(
        openQuestions: 0,
        bankName: name,
        lastSyncedAt: synced == null ? null : DateTime.parse(synced),
        checkFailing: failing,
        quietSince: quiet == null ? null : DateTime.parse(quiet),
      );

  test('says nothing when no open account is linked', () {
    expect(syncSummary([account('a')]), isNull);
    expect(
      syncSummary([account('a', bank: bank(synced: '2026-12-29T04:01:00Z'), archived: true)]),
      isNull,
    );
  });

  test('names the newest check and each bank once', () {
    final said = syncSummary([
      account(
        'card',
        bank: bank(name: 'CITI', synced: '2026-12-29T04:01:00Z'),
      ),
      account(
        'check',
        bank: bank(name: 'Riverbank', synced: '2026-12-29T03:55:00Z'),
      ),
      account(
        'save',
        bank: bank(name: 'Riverbank', synced: '2026-12-29T03:55:00Z'),
      ),
      account('hand'),
    ])!;
    expect(said.said, SyncSaid.synced);
    expect(said.banks, ['CITI', 'Riverbank']);
    expect(said.at, DateTime.parse('2026-12-29T04:01:00Z'));
    expect(said.stale, isFalse);
  });

  test('keeps one unnamed bank as null, and says not synced yet before the first check', () {
    final said = syncSummary([account('a', bank: bank())])!;
    expect(said.said, SyncSaid.never);
    expect(said.banks, [null]);
  });

  test('is stale when a bank cannot be reached, with its last good check', () {
    final said = syncSummary([
      account(
        'card',
        bank: bank(name: 'CITI', synced: '2026-12-29T04:01:00Z'),
      ),
      account(
        'check',
        bank: bank(name: 'Riverbank', synced: '2026-12-27T04:00:00Z', failing: true),
      ),
    ])!;
    expect(said.said, SyncSaid.failing);
    expect(said.banks, ['Riverbank']);
    expect(said.at, DateTime.parse('2026-12-27T04:00:00Z'));
    expect(said.stale, isTrue);
    expect(
      syncSummary([account('a', bank: bank(name: 'CITI', failing: true))])!.said,
      SyncSaid.failingNever,
    );
  });

  test('is stale when a bank has gone quiet, with the oldest date; failing comes first', () {
    final quiet = syncSummary([
      account(
        'card',
        bank: bank(name: 'CITI', quiet: '2026-12-26T10:00:00Z'),
      ),
      account(
        'check',
        bank: bank(name: 'Riverbank', quiet: '2026-12-25T10:00:00Z'),
      ),
    ])!;
    expect(quiet.said, SyncSaid.quiet);
    expect(quiet.banks, ['CITI', 'Riverbank']);
    expect(quiet.at, DateTime.parse('2026-12-25T10:00:00Z'));

    final both = syncSummary([
      account(
        'card',
        bank: bank(name: 'CITI', quiet: '2026-12-26T10:00:00Z'),
      ),
      account('check', bank: bank(name: 'Riverbank', failing: true)),
    ])!;
    expect(both.said, SyncSaid.failingNever);
  });
}
