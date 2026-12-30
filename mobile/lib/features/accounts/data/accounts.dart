import 'dart:collection';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/api_client.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/accounts/domain/balance_correction.dart';
import 'package:nightjar/features/accounts/domain/requests.dart';

/// One account, as `AccountResponse` sends it. Balances are the server's sum — this client never
/// adds a transaction to a balance itself (mobile-app.md, Writes).
final class Account {
  const Account({
    required this.id,
    required this.name,
    required this.type,
    required this.currency,
    required this.balance,
    required this.archived,
    required this.version,
    this.lastFour,
    this.openingBalanceWire = '0',
    this.knownToHaveHistory = false,
    this.bank,
    this.lastActivityOn,
    this.statementDay,
    this.dueDay,
    this.apr,
    this.creditLimit,
  });

  factory Account.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final opening = json.string('openingBalance');
    // Checked as an amount here, so a malformed one is the generic error, not a broken form.
    wireMoney(opening, currency, 'openingBalance');
    return Account(
      id: json.string('id'),
      name: json.string('name'),
      lastFour: json.stringOrNull('lastFour'),
      type: json.string('type'),
      currency: currency,
      balance: wireMoney(json.string('balance'), currency, 'balance'),
      archived: json.boolean('archived'),
      version: json.integer('version'),
      openingBalanceWire: opening,
      // Only the server's own `false` is history. Absent is "not known" (an older server), which
      // offers Delete and leaves the refusal to the server (accounts.md, What was built, 1).
      knownToHaveHistory: !json.booleanOr('empty', fallback: true),
      // Absent from an unlinked account, and from a server older than bank connections.
      bank: switch (json.objectOrNull('bank')) {
        final JsonMap bank => AccountBank.fromJson(bank, currency),
        null => null,
      },
      // Redesign API gap 3: absent from a server a release behind, null while there is no row.
      lastActivityOn: switch (json.stringOrNull('lastActivityOn')) {
        final String day => CalendarDate.parse(day),
        null => null,
      },
      // A card's optional terms; null when not set, on any other type, and from an older server.
      statementDay: json['statementDay'] == null ? null : json.integer('statementDay'),
      dueDay: json['dueDay'] == null ? null : json.integer('dueDay'),
      apr: json.stringOrNull('apr'),
      // A card's limit, as the server sent it; null when not set, and from an older server.
      creditLimit: json.stringOrNull('creditLimit'),
    );
  }

  final String id;
  final String name;
  final String? lastFour;
  final String type;
  final String currency;
  final Money balance;
  final bool archived;
  final int version;

  /// What the account held when tracking started, as the server sent it (`-400.0000`). Kept as
  /// the wire string, because the edit form is reopened with it and compares against it.
  final String openingBalanceWire;

  /// The server said this account has transactions: no Delete, and its currency is locked.
  /// **Never** derived from `balance` and `openingBalance` — an account whose history nets to zero
  /// still has history, and deleting it would destroy records.
  final bool knownToHaveHistory;

  /// What the linked bank account says, or null.
  final AccountBank? bank;

  /// The date of the newest transaction, a balance correction included; null when there is none
  /// or the server is a release behind. *By hand · Aug 9* on the Accounts tab.
  final CalendarDate? lastActivityOn;

  /// A card's statement and due days of the month, and its APR as a percentage string (`22.900`).
  final int? statementDay;
  final int? dueDay;
  final String? apr;

  /// A card's credit limit as the wire string (`5000.0000`), or null: Home's limit bar.
  final String? creditLimit;

  Money get openingBalance => Money.fromWire(openingBalanceWire, currency);

  /// "Travel Card •8820", as the artboards name a card — display sugar, never an identifier.
  String get label => lastFour == null ? name : '$name •$lastFour';
}

/// `AccountResponse.bank` (bank-connections.md rule 32). The balance figures are absent until the
/// bank has sent a balance; every one is the server's.
final class AccountBank {
  const AccountBank({
    required this.openQuestions,
    this.balance,
    this.asOfDate,
    this.ledgerBalance,
    this.difference,
    this.lastSyncedAt,
    this.checkFailing = false,
    this.pendingCount = 0,
    this.pendingTotal,
    this.newRows,
    this.leftOutRows = 0,
    this.syncFrom,
    this.bankName,
    this.quietSince,
  });

  factory AccountBank.fromJson(JsonMap json, String currency) {
    Money? money(String key) => switch (json.stringOrNull(key)) {
      final String wire => wireMoney(wire, currency, key),
      null => null,
    };
    final date = json.stringOrNull('asOfDate');
    final synced = json.stringOrNull('lastSyncedAt');
    return AccountBank(
      balance: money('balance'),
      ledgerBalance: money('ledgerBalance'),
      difference: money('difference'),
      asOfDate: date == null ? null : CalendarDate.parse(date),
      lastSyncedAt: synced == null ? null : DateTime.parse(synced),
      // A server a release behind sends none (#174).
      checkFailing: json.booleanOr('checkFailing', fallback: false),
      openQuestions: json.integer('openQuestions'),
      // #184. A server a release behind sends none of these, and then nothing new shows.
      pendingCount: json.integerOr('pendingCount', fallback: 0),
      pendingTotal: money('pendingTotal'),
      newRows: switch (json.objectOrNull('newRows')) {
        final JsonMap rows => NewBankRows.fromJson(rows),
        null => null,
      },
      leftOutRows: json.integerOr('leftOutRows', fallback: 0),
      syncFrom: switch (json.stringOrNull('syncFrom')) {
        final String day => CalendarDate.parse(day),
        null => null,
      },
      bankName: json.stringOrNull('bankName'),
      quietSince: switch (json.stringOrNull('quietSince')) {
        final String at => DateTime.parse(at),
        null => null,
      },
    );
  }

  final Money? balance;
  final CalendarDate? asOfDate;
  final Money? ledgerBalance;

  /// The bank's balance minus ours.
  final Money? difference;
  final DateTime? lastSyncedAt;

  /// The connection is not reaching the bank now (#174).
  final bool checkFailing;
  final int openQuestions;

  /// Charges the bank still holds as pending (rule 18d): shown, never counted. 0 from an older
  /// server.
  final int pendingCount;

  /// What they add up to, in the account's currency; null from an older server.
  final Money? pendingTotal;

  /// Rows a sync wrote that this viewer has not looked at yet (rule 33d), or null.
  final NewBankRows? newRows;

  /// Rows the bank sent dated before [syncFrom], left out (rule 33e).
  final int leftOutRows;
  final CalendarDate? syncFrom;

  /// The bank's own name, for "Northbank hasn't sent anything new…"; null: say "Your bank".
  final String? bankName;

  /// When the bank last sent something new, only while it has gone quiet (rule 33f).
  final DateTime? quietSince;
}

/// `AccountResponse.bank.newRows` (#184, rule 33d): how many, the bank's dates for them, and
/// whether any is filed under a date before rows already there.
final class NewBankRows {
  const NewBankRows({
    required this.count,
    required this.earliest,
    required this.latest,
    required this.buried,
  });

  factory NewBankRows.fromJson(JsonMap json) => NewBankRows(
    count: json.integer('count'),
    earliest: CalendarDate.parse(json.string('earliest')),
    latest: CalendarDate.parse(json.string('latest')),
    buried: json.booleanOr('buried', fallback: false),
  );

  final int count;
  final CalendarDate earliest;
  final CalendarDate latest;
  final bool buried;
}

/// An amount the server sent, or [UnexpectedJson] naming the field when it is not one — so the
/// cache's reader shows the generic error instead of meeting an exception it does not expect.
Money wireMoney(String wire, String currency, String field) {
  try {
    return Money.fromWire(wire, currency);
  } on FormatException {
    throw UnexpectedJson(field);
  }
}

/// A page of accounts: the rows, and how many the server holds in all, so a screen can say how
/// many it is not showing rather than quietly showing part of a list of money.
final class AccountList extends UnmodifiableListView<Account> {
  AccountList(super.source, {required this.totalElements});

  final int totalElements;
}

/// `GET /api/accounts`, archived included: the archived ones still name old rows, and are left out
/// of every picker for a new entry (`409 account-archived` otherwise).
final class AccountsResource extends CachedResource<AccountList> {
  @override
  String get path => '/api/accounts';

  @override
  Map<String, String> get query => const {'includeArchived': 'true', 'page': '0', 'size': '200'};

  @override
  AccountList decode(JsonMap json) => AccountList([
    for (final account in json.objects('content')) Account.fromJson(account),
  ], totalElements: json.integer('totalElements'));
}

final accountsProvider = NotifierProvider.autoDispose<AccountsResource, Snapshot<AccountList>>(
  AccountsResource.new,
);

/// Every write the accounts screen makes, each sent only when the last request reached the
/// server — `TransactionsWriter`'s pattern.
///
/// **Nothing is queued** (mobile-app.md decision 3): offline, a write throws [AppError.offline]
/// without being sent. After a success the data revision is bumped, so every screen showing a
/// balance asks the server again. No household id anywhere: the server resolves it (ADR-0017).
final class AccountsWriter {
  AccountsWriter(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  Future<JsonMap?> _write(
    String method,
    String path, [
    Object? body,
    // Records money: sent with an Idempotency-Key, one per action (ADR-0063).
    bool idempotent = false,
  ]) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final result = await _api.write(method, path, body: body, idempotent: idempotent);
    _ref.read(dataRevisionProvider.notifier).bump();
    return result;
  }

  static String _one(String id) => '/api/accounts/${Uri.encodeComponent(id)}';

  Future<void> create(AccountForm form) =>
      _write('POST', '/api/accounts', createAccountBody(form), true);

  /// Sends the patch, or nothing when nothing changed. Returns whether anything was sent.
  Future<bool> update(Account original, AccountForm form) async {
    final patch = accountPatch(original, form);
    if (patchIsEmpty(patch)) return false;
    await _write('PATCH', _one(original.id), patch);
    return true;
  }

  /// The server's copy now, read after a `409 stale-version` so the sheet can say what changed.
  Future<Account> latest(String id) async => Account.fromJson(await _api.getJson(_one(id)));

  /// Sub-resources, not a field on `PATCH`: retiring an account is a different act.
  Future<void> archive(Account account) => _write('POST', '${_one(account.id)}/archive');

  Future<void> unarchive(Account account) => _write('POST', '${_one(account.id)}/unarchive');

  /// What a balance correction would do, worked out by the server. Writes nothing and bumps
  /// nothing; a `POST` only so the balance never sits in a URL or a log (#133).
  Future<BalanceCorrectionFigures> previewCorrection(
    Account account, {
    required String statedBalance,
    required CalendarDate asOf,
  }) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final result = await _api.write(
      'POST',
      '${_one(account.id)}/balance-corrections/preview',
      body: balanceCorrectionBody(statedBalance: statedBalance, asOf: asOf),
    );
    if (result == null) throw const AppError.unexpected();
    return _figures(result);
  }

  /// Records the correction: one ledger row for the difference. Sent with an `Idempotency-Key`.
  Future<BalanceCorrectionFigures> correctBalance(
    Account account, {
    required String statedBalance,
    required CalendarDate asOf,
    String? note,
  }) async {
    final result = await _write(
      'POST',
      '${_one(account.id)}/balance-corrections',
      balanceCorrectionBody(statedBalance: statedBalance, asOf: asOf, note: note),
      true,
    );
    if (result == null) throw const AppError.unexpected();
    return _figures(result);
  }

  static BalanceCorrectionFigures _figures(JsonMap json) {
    try {
      return BalanceCorrectionFigures.fromJson(json);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    } on FormatException {
      throw const AppError.unexpected();
    }
  }

  /// Offered only while the account is empty; otherwise `409 account-not-empty`.
  Future<void> delete(Account account) => _write('DELETE', _one(account.id));
}

final accountsWriterProvider = Provider<AccountsWriter>(AccountsWriter.new);
