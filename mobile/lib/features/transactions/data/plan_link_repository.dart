import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:meta/meta.dart';

/// Which of the plan-link routes this server has, learned from a `404` on them (#112).
///
/// A phone may still be talking to a server a release behind, which has none of them. The first
/// `404` hides the control that needs the route, quietly: it is not an error the person caused.
/// Held for this sign-in only and never persisted, so upgrading the server needs nothing more
/// than signing in again.
@immutable
final class PlanLinkSupport {
  const PlanLinkSupport({this.candidates = true, this.billPicker = true});

  /// `GET /api/transactions/{id}/plan-candidates` and `.../plan-link`.
  final bool candidates;

  /// `GET /api/bills/{id}/occurrences/{date}/transaction-candidates`.
  final bool billPicker;

  PlanLinkSupport copyWith({bool? candidates, bool? billPicker}) => PlanLinkSupport(
    candidates: candidates ?? this.candidates,
    billPicker: billPicker ?? this.billPicker,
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
/// is also no route of ours. Only these hide the feature: a `not-found` must never switch linking
/// off for the rest of the sign-in.
bool isNoSuchRoute(AppError error) =>
    error.status == 404 && (error.code == null || error.code == 'request-rejected');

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
  Future<PlanCandidates> candidates(String transactionId) async {
    try {
      return PlanCandidates.fromJson(
        await _api.getJson(
          '/api/transactions/${Uri.encodeComponent(transactionId)}/plan-candidates',
        ),
      );
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) _ref.read(planLinkSupportProvider.notifier).candidatesMissing();
      rethrow;
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// The bill's own picker: unowned money out within 14 days of the due date, nearest first.
  Future<BillTransactionCandidates> billTransactions(
    String billId,
    String dueDate, {
    String? accountId,
  }) async {
    final path =
        '/api/bills/${Uri.encodeComponent(billId)}/occurrences/${Uri.encodeComponent(dueDate)}/transaction-candidates';
    try {
      return BillTransactionCandidates.fromJson(
        await _api.getJson(path, query: {'accountId': ?accountId}),
      );
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) _ref.read(planLinkSupportProvider.notifier).billPickerMissing();
      rethrow;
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
