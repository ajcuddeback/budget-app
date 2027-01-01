import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:meta/meta.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/api_client.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/transactions/domain/plan_link.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';

/// Which of the plan-link routes this server has, learned from a `404` on them (#112).
///
/// A phone may still be talking to a server a release behind, which has none of them. The first
/// `404` hides the control that needs the route, quietly: it is not an error the person caused.
/// Held for this sign-in only and never persisted, so upgrading the server needs nothing more
/// than signing in again.
@immutable
final class PlanLinkSupport {
  const PlanLinkSupport({
    this.candidates = true,
    this.billPicker = true,
    this.formCandidates = true,
    this.duplicates = true,
    this.depositPicker = true,
  });

  /// `GET /api/transactions/{id}/plan-candidates` and `.../plan-link`.
  final bool candidates;

  /// `GET /api/bills/{id}/occurrences/{date}/transaction-candidates`.
  final bool billPicker;

  /// `GET /api/plan-candidates`, the form's "Pays a bill" field (#115).
  final bool formCandidates;

  /// `GET /api/transactions/duplicates`, "Already recorded?" (#115).
  final bool duplicates;

  /// `GET /api/income/{id}/paychecks/{date}/deposit-candidates` (#115). Without it the deposits
  /// are read from the ledger.
  final bool depositPicker;

  PlanLinkSupport copyWith({
    bool? candidates,
    bool? billPicker,
    bool? formCandidates,
    bool? duplicates,
    bool? depositPicker,
  }) => PlanLinkSupport(
    candidates: candidates ?? this.candidates,
    billPicker: billPicker ?? this.billPicker,
    formCandidates: formCandidates ?? this.formCandidates,
    duplicates: duplicates ?? this.duplicates,
    depositPicker: depositPicker ?? this.depositPicker,
  );
}

final class PlanLinkSupportNotifier extends Notifier<PlanLinkSupport> {
  @override
  PlanLinkSupport build() {
    ref.watch(signedInProvider.select((session) => session?.user.id));
    return const PlanLinkSupport();
  }

  void candidatesMissing() => state = state.copyWith(candidates: false);

  void billPickerMissing() => state = state.copyWith(billPicker: false);

  void formCandidatesMissing() => state = state.copyWith(formCandidates: false);

  void duplicatesMissing() => state = state.copyWith(duplicates: false);

  void depositPickerMissing() => state = state.copyWith(depositPicker: false);
}

final planLinkSupportProvider = NotifierProvider<PlanLinkSupportNotifier, PlanLinkSupport>(
  PlanLinkSupportNotifier.new,
);

/// Whether a `404` says the server has **no such route** (a release behind), as opposed to a
/// resource that is not there (a deleted or another household's transaction, bill or account).
///
/// The API answers a route it does not have through Spring's `NoResourceFoundException`, which
/// `ApiExceptionHandler` reshapes as `code: request-rejected`; a missing resource is a
/// `DomainException` with `code: not-found`. A `404` with no problem body at all (a proxy's page)
/// is **not** taken for one (#115): only the server's own answer for a route it lacks hides a
/// feature, so a proxy's page or a `not-found` never switches linking off for the rest of the
/// sign-in.
bool isNoSuchRoute(AppError error) => error.status == 404 && error.code == 'request-rejected';

/// Reads and writes for attaching a recorded transaction to a bill or paycheck. It links and writes
/// no second transaction (ADR-0045). No household id anywhere: the server resolves it (ADR-0017).
///
/// A write is sent only when the last request reached the server, and bumps the data revision so
/// every screen showing a balance or a bill asks again rather than this client patching a figure.
final class PlanLinkApi {
  PlanLinkApi(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  /// `GET /api/transactions/{id}/plan-candidates`. A `404` marks the server as one without it.
  ///
  /// [wider] (0.10.2): every paycheck over months either side, for money in when nothing near the
  /// date is the one. A server a release behind ignores it and answers the near list.
  Future<PlanCandidates> candidates(String transactionId, {bool wider = false}) async {
    try {
      return PlanCandidates.fromJson(
        await _api.getJson(
          '/api/transactions/${Uri.encodeComponent(transactionId)}/plan-candidates',
          query: wider ? const {'wider': 'true'} : const {},
        ),
      );
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) _ref.read(planLinkSupportProvider.notifier).candidatesMissing();
      rethrow;
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// `GET /api/plan-candidates`: what a transaction **not yet saved** could settle (#115). Only the
  /// date and direction are required; the rest narrows the suggestion, and the amount is only
  /// read for the informational `amountMatches`. A `404 request-rejected` marks the server as one
  /// without it, and the field is hidden.
  Future<PlanCandidates> formCandidates({
    required CalendarDate date,
    required bool outgoing,
    String? amount,
    String? accountId,
    String? payeeName,
    String? currency,
  }) async {
    try {
      return PlanCandidates.fromJson(
        await _api.getJson(
          '/api/plan-candidates',
          query: {
            'date': date.iso,
            'direction': outgoing ? 'OUT' : 'IN',
            if (amount != null && amount.isNotEmpty) 'amount': amount,
            if (accountId != null && accountId.isNotEmpty) 'accountId': accountId,
            if (payeeName != null && payeeName.trim().isNotEmpty) 'payeeName': payeeName.trim(),
            if (currency != null && currency.isNotEmpty) 'currency': currency,
          },
        ),
      );
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) {
        _ref.read(planLinkSupportProvider.notifier).formCandidatesMissing();
      }
      rethrow;
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// `GET /api/transactions/duplicates`: "Already recorded?". **Advisory**: any failure, an older
  /// server included, answers "nothing found" so the save goes ahead.
  Future<DuplicateCheck> duplicates({
    required String accountId,
    required String amount,
    required CalendarDate date,
    String? payeeName,
  }) async {
    if (!_ref.read(planLinkSupportProvider).duplicates) return DuplicateCheck.none;
    try {
      return DuplicateCheck.fromJson(
        await _api.getJson(
          '/api/transactions/duplicates',
          query: {
            'accountId': accountId,
            'amount': amount,
            'date': date.iso,
            if (payeeName != null && payeeName.trim().isNotEmpty) 'payeeName': payeeName.trim(),
          },
        ),
      );
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) _ref.read(planLinkSupportProvider.notifier).duplicatesMissing();
      return DuplicateCheck.none;
    } on UnexpectedJson {
      return DuplicateCheck.none;
    }
  }

  /// The bill's own picker: unowned money out within 14 days of the due date, nearest first.
  Future<RecordedCandidates> billTransactions(
    String billId,
    String dueDate, {
    String? accountId,
  }) async {
    final path =
        '/api/bills/${Uri.encodeComponent(billId)}/occurrences/${Uri.encodeComponent(dueDate)}/transaction-candidates';
    try {
      return RecordedCandidates.fromJson(
        await _api.getJson(path, query: {'accountId': ?accountId}),
      );
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) _ref.read(planLinkSupportProvider.notifier).billPickerMissing();
      rethrow;
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// [billTransactions], or null on a server without the route (as learned) or a failed read: for
  /// an offer that is a convenience, where nothing is said.
  Future<RecordedCandidates?> tryBillTransactions(String billId, CalendarDate dueDate) async {
    if (!_ref.read(planLinkSupportProvider).billPicker) return null;
    try {
      return await billTransactions(billId, dueDate.iso);
    } on AppError {
      return null;
    }
  }

  /// The paycheck's own picker: unowned money in within 14 days of the pay date, in the
  /// household's currency, nearest first, at most one row `suggestedBy` (#115). A `404
  /// request-rejected` marks the server as one without it.
  Future<RecordedCandidates> depositCandidates(
    String sourceId,
    CalendarDate payDate, {
    String? accountId,
  }) async {
    final path =
        '/api/income/${Uri.encodeComponent(sourceId)}/paychecks/${Uri.encodeComponent(payDate.iso)}/deposit-candidates';
    try {
      return RecordedCandidates.fromJson(
        await _api.getJson(path, query: {'accountId': ?accountId}),
      );
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) _ref.read(planLinkSupportProvider.notifier).depositPickerMissing();
      rethrow;
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// [depositCandidates], or null on a server without the route (as learned) or a failed read.
  Future<RecordedCandidates?> tryDepositCandidates(
    String sourceId,
    CalendarDate payDate, {
    String? accountId,
  }) async {
    if (!_ref.read(planLinkSupportProvider).depositPicker) return null;
    try {
      return await depositCandidates(sourceId, payDate, accountId: accountId);
    } on AppError {
      return null;
    }
  }

  /// The deposits a paycheck could be received from: [depositCandidates], or on a server without
  /// that route, the ledger read and filtered here.
  Future<List<TransactionCandidate>> deposits(
    String sourceId,
    CalendarDate payDate, {
    required String currency,
    String? accountId,
  }) async {
    if (_ref.read(planLinkSupportProvider).depositPicker) {
      try {
        return (await depositCandidates(sourceId, payDate, accountId: accountId)).transactions;
      } on AppError catch (error) {
        if (!isNoSuchRoute(error)) rethrow;
      }
    }
    return await _ledgerDeposits(payDate, currency: currency);
  }

  /// A server a release behind lists no deposits, so one ledger page is read and what could be
  /// linked is kept; the server still refuses the rest (`409 transaction-already-planned`,
  /// `422 plan-link-not-applicable`).
  Future<List<TransactionCandidate>> _ledgerDeposits(
    CalendarDate around, {
    required String currency,
  }) async {
    final day = around.forPicker;
    CalendarDate shifted(int days) =>
        CalendarDate.of(DateTime(day.year, day.month, day.day + days));
    try {
      final ledger = Ledger.fromJson(
        await _api.getJson(
          '/api/transactions',
          query: LedgerQuery(from: shifted(-14), to: shifted(14)).toQuery(),
        ),
      );
      int apart(CalendarDate date) => date.forPicker.difference(day).inDays.abs();
      return [
        for (final row in ledger.content)
          if (!row.outgoing &&
              row.amount.amount.sign > 0 &&
              !row.transfer &&
              row.envelope == null &&
              row.bill == null &&
              row.income == null &&
              row.goalName == null &&
              row.savedForName == null &&
              row.amount.currency == currency)
            TransactionCandidate(
              id: row.id,
              accountId: row.accountId,
              accountName: row.accountName,
              date: row.date,
              amount: row.amount,
              payeeName: row.payeeName,
            ),
      ]..sort((a, b) => apart(a.date).compareTo(apart(b.date)));
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  Future<PlanLinked> attach(String transactionId, Map<String, Object> body) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final result = await _api.write(
      'POST',
      '/api/transactions/${Uri.encodeComponent(transactionId)}/plan-link',
      body: body,
      idempotent: true,
    );
    _ref.read(dataRevisionProvider.notifier).bump();
    return PlanLinked.fromJson(result);
  }

  Future<void> detach(String transactionId) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    await _api.write('DELETE', '/api/transactions/${Uri.encodeComponent(transactionId)}/plan-link');
    _ref.read(dataRevisionProvider.notifier).bump();
  }
}

final planLinkApiProvider = Provider<PlanLinkApi>(PlanLinkApi.new);
