import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:meta/meta.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/api_client.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/requests.dart';
import 'package:nightjar/features/bills/domain/terms.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart';
import 'package:nightjar/features/transactions/domain/plan_link.dart';
import 'package:nightjar/features/whats_new/data/release_notes.dart';
import 'package:nightjar/shared/year_month.dart';

/// Which bills to read: one month's, and whether retired ones come too.
///
/// The Bills tab reads retired bills as well, so the screen lists them apart without a second
/// request that could disagree with the first; the debt dialog offers active ones only.
@immutable
final class BillsQuery {
  const BillsQuery(this.period, {this.includeInactive = true});

  final YearMonth period;
  final bool includeInactive;

  @override
  bool operator ==(Object other) =>
      other is BillsQuery && other.period == period && other.includeInactive == includeInactive;

  @override
  int get hashCode => Object.hash(period, includeInactive);
}

/// `GET /api/bills?period=&includeInactive=` — the month's bills, each with the occurrences its
/// schedule implies. No household id anywhere: the server resolves it (ADR-0017).
final class BillsResource extends CachedResource<BillsPage> {
  BillsResource(this.billsQuery);

  final BillsQuery billsQuery;

  @override
  Snapshot<BillsPage> build() {
    // What every read shows, cached or fresh, is noted for the delete confirmation (#212).
    listenSelf((_, next) {
      final page = next.data;
      if (page != null) ref.read(saveUpSeenProvider).note(page);
    });
    return super.build();
  }

  @override
  String get path => '/api/bills';

  @override
  Map<String, String> get query => {
    'period': billsQuery.period.wire,
    'includeInactive': '${billsQuery.includeInactive}',
  };

  @override
  BillsPage decode(JsonMap json) => BillsPage.fromJson(json);
}

final billsProvider = NotifierProvider.autoDispose
    .family<BillsResource, Snapshot<BillsPage>, BillsQuery>(BillsResource.new);

/// What the bills read so far say about saving up (#212): whether the server offers it, and which
/// bills save up. Home reads this month's on every launch. Only ever widened, and forgotten with
/// the session: a hint for whether to ask more, never a figure.
final class SaveUpSeen {
  bool _offered = false;
  final Set<String> _saving = {};

  void note(BillsPage page) {
    _offered = _offered || page.saveUpOffered;
    for (final bill in page.content) {
      if (bill.saveUp != null) _saving.add(bill.id);
    }
  }

  /// Whether a payment of [billId] may have moved money back from savings: the server offers
  /// saving up, or that bill saves up. False before any read, and always on a server a release
  /// behind, which sends neither.
  bool mayHaveSavings(String billId) => _offered || _saving.contains(billId);
}

final saveUpSeenProvider = Provider<SaveUpSeen>((ref) {
  ref.watch(signedInProvider.select((s) => (s?.epoch, s?.membership?.householdId)));
  return SaveUpSeen();
});

/// `GET /api/income?period=&includeInactive=true` — the month's sources and what they come to.
final class IncomeResource extends CachedResource<IncomeList> {
  IncomeResource(this.period);

  final YearMonth period;

  @override
  String get path => '/api/income';

  @override
  Map<String, String> get query => {'period': period.wire, 'includeInactive': 'true'};

  @override
  IncomeList decode(JsonMap json) => IncomeList.fromJson(json);
}

final incomeProvider = NotifierProvider.autoDispose
    .family<IncomeResource, Snapshot<IncomeList>, YearMonth>(IncomeResource.new);

/// `GET /api/income/{id}?period=` — one source, for the account the weekly check-in's *Mark
/// received* would deposit into: the check-in line's account is the matched hint's, not the
/// source's (#87). Null when it cannot be read (offline, an older server): the sheet then offers no
/// deposit choice and the request leaves `recordDeposit` out, as before.
Future<IncomeSource?> readIncomeSource(ApiClient? api, String id, YearMonth period) async {
  if (api == null) return null;
  try {
    final json = await api.getJson(
      '/api/income/${Uri.encodeComponent(id)}',
      query: {'period': period.wire},
    );
    return IncomeSource.fromJson(json);
  } on Object {
    return null;
  }
}

/// The move back from savings a bill's payment has (#212): one it recorded is removed with it, the
/// bank's transfer it linked (`fundMoveRecorded` false) is only unlinked, so the confirmation says
/// which. A move with no flag (a server a release behind) reads as recorded. Read from the bill's
/// month, retired bills included (a retired bill's payment can still have its move); null for a
/// payment that moved nothing, or when it cannot be read (offline, an older server), which leaves
/// the words as before.
Future<({Money amount, String account, bool recorded})?> readPaymentMove(
  ApiClient? api,
  String billId,
  CalendarDate dueDate,
) async {
  if (api == null) return null;
  try {
    final json = await api.getJson(
      '/api/bills',
      query: {'period': YearMonth.of(dueDate).wire, 'includeInactive': 'true'},
    );
    final bill = BillsPage.fromJson(json).content.where((b) => b.id == billId).firstOrNull;
    final saveUp = bill?.saveUp;
    final paid = bill?.occurrences.where((o) => o.dueDate == dueDate).firstOrNull;
    final covered = paid?.fundCovered;
    if (saveUp == null || paid?.fundMoveTransactionId == null || covered == null) return null;
    return (
      amount: bill!.money(covered),
      account: saveUp.accountName,
      recorded: paid?.fundMoveRecorded != false,
    );
  } on Object {
    return null;
  }
}

/// `GET /api/periods/{period}/summary` — **one** request for the headline, so it cannot disagree
/// with the blocks beneath it. The subtraction is the server's; this client only shows it.
final class PeriodSummaryResource extends CachedResource<PeriodSummary> {
  PeriodSummaryResource(this.period);

  final YearMonth period;

  @override
  String get path => '/api/periods/${period.wire}/summary';

  @override
  PeriodSummary decode(JsonMap json) => PeriodSummary.fromJson(json);
}

final periodSummaryProvider = NotifierProvider.autoDispose
    .family<PeriodSummaryResource, Snapshot<PeriodSummary>, YearMonth>(PeriodSummaryResource.new);

/// `GET /api/bills/{id}/terms` — the bill's amount history, oldest first, as a bare array
/// (ADR-0056). Any member may read it, and it is cached, so a `VIEWER` on a train can still read
/// it. Failure-tolerant by design: a server a release behind answers 404 and the section is simply
/// absent — the screen never fails for want of it.
final class BillTermsResource extends CachedResource<List<BillTermsRow>> {
  BillTermsResource(this.id);

  final String id;

  @override
  String get path => '/api/bills/${Uri.encodeComponent(id)}/terms';

  @override
  List<BillTermsRow> decode(JsonMap json) => throw const UnexpectedJson('terms are a list');

  @override
  List<BillTermsRow> decodeBody(String body) => decodeBillTerms(body);
}

final billTermsProvider = NotifierProvider.autoDispose
    .family<BillTermsResource, Snapshot<List<BillTermsRow>>, String>(BillTermsResource.new);

/// The month the phone's own calendar is in — a calendar question (the web's `currentPeriod`).
YearMonth currentPeriod(DateTime now) => YearMonth.of(CalendarDate.of(now));

/// Every write Bills & income makes, each sent only when the last request reached the server.
///
/// **Nothing is queued** (mobile-app.md decision 3): offline, a write throws [AppError.offline]
/// without being sent — the screen disables the control first, and this is the second refusal
/// behind it. After a success the data revision is bumped, so every screen re-reads rather than
/// this client patching a figure. Each body is the web's.
final class BillsWriter {
  BillsWriter(this._ref);

  final Ref _ref;

  Future<JsonMap?> _write(
    String method,
    String path, [
    Object? body,
    // Records money: sent with an Idempotency-Key, one per action (ADR-0063).
    bool idempotent = false,
  ]) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final result = await api.write(method, path, body: body, idempotent: idempotent);
    _ref.read(dataRevisionProvider.notifier).bump();
    return result;
  }

  static String _bill(String id) => '/api/bills/${Uri.encodeComponent(id)}';

  static String _occurrence(String billId, CalendarDate dueDate) =>
      '${_bill(billId)}/occurrences/${Uri.encodeComponent(dueDate.iso)}';

  static String _income(String id) => '/api/income/${Uri.encodeComponent(id)}';

  static String _paycheck(String sourceId, CalendarDate payDate) =>
      '${_income(sourceId)}/paychecks/${Uri.encodeComponent(payDate.iso)}';

  /// Records a status against one occurrence, addressed by **its own due date** — keying on the
  /// month would cap a weekly bill at one settled payment out of four or five.
  ///
  /// Answers what the server did on the loan (0.8.2), never what the body asked.
  Future<PlanLinked> record(String billId, CalendarDate dueDate, Map<String, Object?> body) async {
    final answer = PlanLinked.fromJson(
      await _write('PUT', _occurrence(billId, dueDate), body, true),
    );
    // A payment recorded against the bill's debt moved that debt's balance, history and plan (#127).
    if (body['recordDebtPayment'] == true || answer.debtPaymentRecorded) {
      _ref
        ..invalidate(debtsProvider)
        ..invalidate(debtPlanProvider)
        ..invalidate(debtDetailProvider)
        ..invalidate(debtPaymentsProvider)
        ..invalidate(debtScheduleProvider)
        ..invalidate(planHistoryProvider);
    }
    return answer;
  }

  /// One-tap "I paid it", dated by the phone's own calendar as it is at the tap and **recorded in
  /// [paidFromAccountId]** (#115): Mark paid on Budget means money moved.
  Future<PlanLinked> markPaid(
    String billId,
    CalendarDate dueDate, {
    required String paidFromAccountId,
    bool recordDebtPayment = false,
    String? bankMatchToken,
    String? actualAmount,
    bool bankRowsDeclined = false,
    bool moveFromSavings = false,
  }) => record(
    billId,
    dueDate,
    markPaidBody(
      CalendarDate.of(_ref.read(clockProvider)()),
      paidFromAccountId: paidFromAccountId,
      recordDebtPayment: recordDebtPayment,
      bankMatchToken: bankMatchToken,
      actualAmount: actualAmount,
      bankRowsDeclined: bankRowsDeclined,
      moveFromSavings: moveFromSavings,
    ),
  );

  /// "Use a transaction already recorded": links it and marks the occurrence paid from it. Nothing
  /// is written but the link, so no balance moves.
  Future<PlanLinked> linkPaid(
    String billId,
    CalendarDate dueDate,
    String transactionId, {
    bool? recordDebtPayment,
    bool secondDebtPayment = false,
  }) => record(
    billId,
    dueDate,
    linkPaidBody(
      transactionId,
      recordDebtPayment: recordDebtPayment,
      secondDebtPayment: secondDebtPayment,
    ),
  );

  /// Marks [occurrence] paid by [transactionId], a transaction already recorded, and says what the
  /// server did on the loan (0.8.2), never what the box asked. An unpaid occurrence is [linkPaid];
  /// one already paid with no transaction is filled in through the hand attach.
  Future<PlanLinked> linkRecorded(
    Bill bill,
    BillOccurrence occurrence,
    String transactionId, {
    // The debt box as shown, or null when none was (0.8.2: sent then as absent).
    required bool? recordDebt,
    // Ticked past "already logged" (0.8.2): a second payment, on purpose.
    bool secondDebtPayment = false,
  }) async {
    if (occurrence.status == OccurrenceStatus.due) {
      return await linkPaid(
        bill.id,
        occurrence.dueDate,
        transactionId,
        recordDebtPayment: recordDebt,
        secondDebtPayment: secondDebtPayment,
      );
    }
    return await _ref.read(planLinkApiProvider).attach(transactionId, {
      'billId': bill.id,
      'dueDate': occurrence.dueDate.iso,
      'recordDebtPayment': ?recordDebt,
      if (recordDebt == true && secondDebtPayment) 'secondDebtPayment': true,
    });
  }

  /// Forgets what was recorded, so the date reads as its projection again. **Not** marking it due.
  Future<void> forget(String billId, CalendarDate dueDate) =>
      _write('DELETE', _occurrence(billId, dueDate));

  /// Forgets a payment this phone recorded, but only while it is still that payment: the
  /// occurrence is re-read and left alone, returning false, unless it is still `PAID` with the
  /// [recorded] occurrence's transaction and account. Someone may have relinked or re-recorded it
  /// since, and Undo must never take away what they did.
  Future<bool> forgetIfUnchanged(String billId, CalendarDate dueDate, JsonMap? recorded) async {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final now = Bill.fromJson(
      await api.getJson(_bill(billId), query: {'period': YearMonth.of(dueDate).wire}),
    ).occurrences.where((o) => o.dueDate == dueDate).firstOrNull;
    final unchanged =
        recorded != null &&
        now != null &&
        now.status == OccurrenceStatus.paid &&
        now.transactionId != null &&
        now.transactionId == recorded.stringOrNull('transactionId') &&
        now.paidFromAccountId == recorded.stringOrNull('paidFromAccountId');
    if (unchanged) await forget(billId, dueDate);
    return unchanged;
  }

  /// Returns the new bill's id, for a step that follows it ("Looks like a bill", #98).
  Future<String?> createBill(BillForm form) async =>
      (await _write('POST', '/api/bills', createBillBody(form)))?.stringOrNull('id');

  /// Sends the patch, or nothing when nothing changed. Returns whether anything was sent.
  Future<bool> updateBill(Bill original, BillForm form) async {
    final patch = billPatch(original, form);
    if (patchIsEmpty(patch)) return false;
    await _write('PATCH', _bill(original.id), patch);
    return true;
  }

  /// Removes one change of amount; the amount falls back to the row before it. The first row stays
  /// (`409 terms-first-row-required`). No transaction or recorded payment is touched.
  Future<void> removeTerms(String billId, String termsId) =>
      _write('DELETE', '${_bill(billId)}/terms/${Uri.encodeComponent(termsId)}');

  Future<void> setBillActive(Bill bill, {required bool active}) =>
      _write('PATCH', _bill(bill.id), activePatch(bill.version, active: active));

  /// Deletes the bill and what was recorded about it. No transaction is deleted (ADR-0025).
  Future<void> deleteBill(Bill bill) => _write('DELETE', _bill(bill.id));

  Future<void> createIncome(IncomeForm form) =>
      _write('POST', '/api/income', createIncomeBody(form));

  Future<bool> updateIncome(IncomeSource original, IncomeForm form, CalendarDate today) async {
    final patch = incomePatch(original, form, today);
    if (patchIsEmpty(patch)) return false;
    await _write('PATCH', _income(original.id), patch);
    return true;
  }

  /// Changes the plan figure of the paycheck on [payDate], and of the ones after it (ADR-0044).
  /// Moves no money: a plan is not a deposit.
  Future<void> changePlannedFrom(IncomeSource source, CalendarDate payDate, String amount) =>
      _write('PATCH', _income(source.id), plannedFromPatch(source.version, amount, payDate));

  Future<void> setIncomeActive(IncomeSource source, {required bool active}) =>
      _write('PATCH', _income(source.id), activePatch(source.version, active: active));

  Future<void> retireIncome(IncomeSource source, CalendarDate endDate) =>
      _write('PATCH', _income(source.id), retireIncomePatch(source.version, endDate));

  Future<void> deleteIncome(IncomeSource source) => _write('DELETE', _income(source.id));

  /// Marks one paycheck received with what arrived, addressed by its pay date (ADR-0044), and
  /// records the deposit in the source's account when [recordDeposit] (#87, #115).
  Future<void> receive(
    String sourceId,
    CalendarDate payDate,
    String receivedAmount, {
    bool recordDeposit = false,
    String? keepTransactionId,
    String? bankMatchToken,
    bool bankRowsDeclined = false,
  }) => _write(
    'PUT',
    _paycheck(sourceId, payDate),
    receiveBody(
      receivedAmount,
      recordDeposit: recordDeposit,
      keepTransactionId: keepTransactionId,
      bankMatchToken: bankMatchToken,
      bankRowsDeclined: bankRowsDeclined,
    ),
    true,
  );

  /// Marks it received from a deposit already recorded: links it, and writes nothing else.
  Future<void> linkDeposit(String sourceId, CalendarDate payDate, String transactionId) =>
      _write('PUT', _paycheck(sourceId, payDate), linkDepositBody(transactionId), true);

  /// Undo: the paycheck counts its plan figure again.
  Future<void> undoReceipt(String sourceId, CalendarDate payDate) =>
      _write('DELETE', _paycheck(sourceId, payDate));

  /// "Set aside" for a bill saving up (#212): records a transfer into its savings account, or links
  /// the bank's money-in row there. Records money, so it carries an Idempotency-Key.
  Future<void> setAside(String billId, Map<String, Object?> body) =>
      _write('POST', '${_bill(billId)}/set-asides', body, true);

  /// "Move $600 from Savings", later (#212): the server links the bank's transfer when there is one.
  /// With the [transactionId] the read offered (`bankTransferToLink`, N8), "Link the bank's
  /// transfer": it links that one, or is refused when it is gone.
  Future<void> moveFromSavings(String billId, CalendarDate dueDate, {String? transactionId}) =>
      _write(
        'POST',
        '${_occurrence(billId, dueDate)}/move-from-savings',
        moveFromSavingsBody(transactionId),
        true,
      );

  /// Removes a mapping a weekly check-in remembered. What was recorded stays recorded.
  Future<void> unmap(BillMapping mapping) =>
      _write('DELETE', '/api/charge-rules/${Uri.encodeComponent(mapping.ruleId)}');
}

final billsWriterProvider = Provider<BillsWriter>(BillsWriter.new);

/// Whether to offer **One time** on a schedule (#104): true only once the server's release notes
/// show a release that has it ([serverHasOneTime]). While they are unread, and on a server that
/// answers 404 or cannot be reached with nothing cached, it is false.
final oneTimeOfferedProvider = Provider.autoDispose<bool>((ref) {
  final releases = ref.watch(releaseNotesProvider.select((s) => s.data));
  return releases != null && serverHasOneTime([for (final r in releases) r.version]);
});

/// Whether to offer **Every few months** (#210), read the way [oneTimeOfferedProvider] reads One
/// time: only once the release notes show a release after `lastReleaseWithoutEveryFewMonths`.
final everyFewMonthsOfferedProvider = Provider.autoDispose<bool>((ref) {
  final releases = ref.watch(releaseNotesProvider.select((s) => s.data));
  return releases != null && serverHasEveryFewMonths([for (final r in releases) r.version]);
});
