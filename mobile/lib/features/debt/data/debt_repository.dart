import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/domain/history.dart';
import 'package:nightjar/features/debt/domain/planned_extra.dart';
import 'package:nightjar/features/debt/domain/requests.dart';
import 'package:nightjar/features/debt/domain/terms.dart';

/// `GET /api/debts?includeArchived=false` — every debt, with its derived balance, rung, payment and
/// clear date. No household id anywhere: the server resolves it (ADR-0017).
final class DebtsResource extends CachedResource<DebtList> {
  @override
  String get path => '/api/debts';

  @override
  Map<String, String> get query => const {'includeArchived': 'false'};

  @override
  DebtList decode(JsonMap json) => DebtList.fromJson(json);
}

final debtsProvider = NotifierProvider.autoDispose<DebtsResource, Snapshot<DebtList>>(
  DebtsResource.new,
);

/// `GET /api/debts?includeArchived=true` — every debt, the ones removed from the plan included:
/// Show archived and Put back, and what Follow the linked card checks a card against (ADR-0092).
final class AllDebtsResource extends CachedResource<DebtList> {
  @override
  String get path => '/api/debts';

  @override
  Map<String, String> get query => const {'includeArchived': 'true'};

  @override
  DebtList decode(JsonMap json) => DebtList.fromJson(json);
}

final allDebtsProvider = NotifierProvider.autoDispose<AllDebtsResource, Snapshot<DebtList>>(
  AllDebtsResource.new,
);

/// `GET /api/debt-plan` — the strategy, the amount, the order and **both** projections.
final class DebtPlanResource extends CachedResource<Plan> {
  @override
  String get path => '/api/debt-plan';

  @override
  Plan decode(JsonMap json) => Plan.fromJson(json);
}

final debtPlanProvider = NotifierProvider.autoDispose<DebtPlanResource, Snapshot<Plan>>(
  DebtPlanResource.new,
);

/// `GET /api/debt-plan/projection?extraAmount=` — the what-if. **A read that writes nothing**: the
/// plan re-run with fifty more extra a month. Its amount is the household's own figure, which the
/// page already shows; moving it to a body would refuse it to a `VIEWER` (debt-plan.md).
final class WhatIfResource extends CachedResource<Plan> {
  WhatIfResource(this.extraAmount);

  final String extraAmount;

  @override
  String get path => '/api/debt-plan/projection';

  @override
  Map<String, String> get query => {'extraAmount': extraAmount};

  @override
  Plan decode(JsonMap json) => Plan.fromJson(json);
}

final whatIfProvider = NotifierProvider.autoDispose.family<WhatIfResource, Snapshot<Plan>, String>(
  WhatIfResource.new,
);

/// `GET /api/debts/{id}` — the terms with their sources, and the chart's two lines.
final class DebtDetailResource extends CachedResource<DebtDetail> {
  DebtDetailResource(this.id);

  final String id;

  @override
  String get path => '/api/debts/${Uri.encodeComponent(id)}';

  @override
  DebtDetail decode(JsonMap json) => DebtDetail.fromJson(json);
}

final debtDetailProvider = NotifierProvider.autoDispose
    .family<DebtDetailResource, Snapshot<DebtDetail>, String>(DebtDetailResource.new);

/// `GET /api/debts/{id}/payments?page=0&size=50` — the first page of the history, the only one
/// cached.
final class DebtPaymentsResource extends CachedResource<DebtPaymentPage> {
  DebtPaymentsResource(this.id);

  final String id;

  @override
  String get path => '/api/debts/${Uri.encodeComponent(id)}/payments';

  @override
  Map<String, String> get query => const {'page': '0', 'size': '50'};

  @override
  DebtPaymentPage decode(JsonMap json) => DebtPaymentPage.fromJson(json);
}

final debtPaymentsProvider = NotifierProvider.autoDispose
    .family<DebtPaymentsResource, Snapshot<DebtPaymentPage>, String>(DebtPaymentsResource.new);

/// `GET /api/debts/{id}/schedule` — month by month, by year. Read only when its section is opened:
/// a `VIEWER` may read it, and it can run to hundreds of rows.
final class DebtScheduleResource extends CachedResource<DebtSchedule> {
  DebtScheduleResource(this.id);

  final String id;

  @override
  String get path => '/api/debts/${Uri.encodeComponent(id)}/schedule';

  @override
  DebtSchedule decode(JsonMap json) => DebtSchedule.fromJson(json);
}

final debtScheduleProvider = NotifierProvider.autoDispose
    .family<DebtScheduleResource, Snapshot<DebtSchedule>, String>(DebtScheduleResource.new);

/// `GET /api/debt-plan/history?range=1y|all` — *Balance to zero* as it actually went: the Actual
/// line, its milestones and what was paid each month (#73). Failure-tolerant by design: a server a
/// release behind answers 404, and a read that fails leaves the chart as it was — the screen never
/// fails for want of it.
final class PlanHistoryResource extends CachedResource<PlanHistory> {
  PlanHistoryResource(this.range);

  final PlanHistoryRange range;

  @override
  String get path => '/api/debt-plan/history';

  @override
  Map<String, String> get query => {'range': range.wire};

  @override
  PlanHistory decode(JsonMap json) => PlanHistory.fromJson(json);
}

final planHistoryProvider = NotifierProvider.autoDispose
    .family<PlanHistoryResource, Snapshot<PlanHistory>, PlanHistoryRange>(PlanHistoryResource.new);

/// `GET /api/debts/{id}/balances?page=0&size=50` — every balance kept for a debt, newest date
/// first. A server a release behind answers 404 and the card is simply absent.
final class KeptBalancesResource extends CachedResource<KeptBalancePage> {
  KeptBalancesResource(this.id);

  final String id;

  @override
  String get path => '/api/debts/${Uri.encodeComponent(id)}/balances';

  @override
  Map<String, String> get query => const {'page': '0', 'size': '50'};

  @override
  KeptBalancePage decode(JsonMap json) => KeptBalancePage.fromJson(json);
}

final keptBalancesProvider = NotifierProvider.autoDispose
    .family<KeptBalancesResource, Snapshot<KeptBalancePage>, String>(KeptBalancesResource.new);

/// `GET /api/debts/{id}/terms` — the debt's history of terms, oldest first, as a bare array
/// (ADR-0056). Failure-tolerant by design: a server a release behind answers 404 and the card is
/// simply absent.
final class DebtTermsResource extends CachedResource<List<DebtTermsRow>> {
  DebtTermsResource(this.id);

  final String id;

  @override
  String get path => '/api/debts/${Uri.encodeComponent(id)}/terms';

  @override
  List<DebtTermsRow> decode(JsonMap json) => throw const UnexpectedJson('terms are a list');

  @override
  List<DebtTermsRow> decodeBody(String body) => decodeDebtTerms(body);
}

final debtTermsProvider = NotifierProvider.autoDispose
    .family<DebtTermsResource, Snapshot<List<DebtTermsRow>>, String>(DebtTermsResource.new);

/// `GET /api/debt-plan/planned-extras?debtId=` — one debt's own planned extras, past months too
/// (#68, ADR-0057). Failure-tolerant by design: a server a release behind answers 404 and the card
/// is simply absent.
final class PlannedExtrasResource extends CachedResource<PlannedExtraPage> {
  PlannedExtrasResource(this.debtId);

  final String debtId;

  @override
  String get path => '/api/debt-plan/planned-extras';

  @override
  Map<String, String> get query => {'debtId': debtId, 'size': '100'};

  @override
  PlannedExtraPage decode(JsonMap json) => PlannedExtraPage.fromJson(json);
}

final plannedExtrasProvider = NotifierProvider.autoDispose
    .family<PlannedExtrasResource, Snapshot<PlannedExtraPage>, String>(PlannedExtrasResource.new);

/// `GET /api/debt-plan/planned-extras?from=YYYY-MM` — everything planned from this month on, any
/// debt: what a payment dated in one of those months could count toward.
final class OpenPlannedExtrasResource extends CachedResource<PlannedExtraPage> {
  OpenPlannedExtrasResource(this.from);

  /// The current month, `YYYY-MM`.
  final String from;

  @override
  String get path => '/api/debt-plan/planned-extras';

  @override
  Map<String, String> get query => {'from': from, 'size': '100'};

  @override
  PlannedExtraPage decode(JsonMap json) => PlannedExtraPage.fromJson(json);
}

final openPlannedExtrasProvider = NotifierProvider.autoDispose
    .family<OpenPlannedExtrasResource, Snapshot<PlannedExtraPage>, String>(
      OpenPlannedExtrasResource.new,
    );

/// One planned extra, read whole: the Budget lists a row by id, debt and amounts only, and the edit
/// sheet needs the note, the paid part and the version. `GET /api/debt-plan/planned-extras?month=`
/// (the existing list call), then the row with this id. Null when it is gone (someone deleted it).
/// Throws the [AppError] of a failed read.
final plannedExtraReaderProvider =
    Provider<Future<PlannedExtra?> Function(String month, String id)>(
      (ref) => (month, id) async {
        final api = ref.read(apiClientProvider);
        if (api == null) throw const AppError.unexpected();
        final body = await api.getText(
          '/api/debt-plan/planned-extras',
          query: {'month': month, 'size': '100'},
        );
        final PlannedExtraPage page;
        try {
          page = PlannedExtraPage.fromJson(decodeObject(body));
        } on Object {
          throw const AppError.unexpected();
        }
        for (final row in page.content) {
          if (row.id == id) return row;
        }
        return null;
      },
    );

/// `GET /api/debt-plan/planned-extras/limits?month=[&excludeId=]` (#128): the most each target can
/// take that month without overpaying. **Null when there is no answer** — a server a release behind
/// (404), unreachable, or a body this build cannot read — and the sheet then behaves as before; the
/// server still refuses an overpayment (`422 planned-extra-over-balance`).
final plannedExtraLimitsReaderProvider =
    Provider<Future<List<PlannedExtraLimit>?> Function(String month, {String? excludeId})>(
      (ref) => (month, {excludeId}) async {
        final api = ref.read(apiClientProvider);
        if (api == null) return null;
        try {
          final body = await api.getText(
            '/api/debt-plan/planned-extras/limits',
            query: {'month': month, 'excludeId': ?excludeId},
          );
          return plannedExtraLimitsFromJson(decodeObject(body));
        } on Object {
          return null;
        }
      },
    );

/// Every write the debt screens make, each sent only when the last request reached the server.
/// **Nothing is queued**; after a success every screen re-reads. Each body is the web's.
final class DebtWriter {
  DebtWriter(this._ref);

  final Ref _ref;

  Future<JsonMap?> _send(
    String method,
    String path,
    Object? body, {
    required bool bump,
    // Records money: sent with an Idempotency-Key, one per action (ADR-0063).
    bool idempotent = false,
  }) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final result = await api.write(method, path, body: body, idempotent: idempotent);
    if (bump) _ref.read(dataRevisionProvider.notifier).bump();
    return result;
  }

  static String _debt(String id) => '/api/debts/${Uri.encodeComponent(id)}';

  /// **Remove from plan**: archives the debt. It leaves the plan and net worth; its history stays.
  Future<void> archive(Debt debt) =>
      _send('POST', '${_debt(debt.id)}/archive', const {}, bump: true);

  /// **Put back**: the debt returns to the plan. The server refuses one that would count a card
  /// twice (`409 debt-follows-card`, `card-has-debt`).
  Future<void> unarchive(Debt debt) =>
      _send('POST', '${_debt(debt.id)}/unarchive', const {}, bump: true);

  /// **Follow the linked card** (ADR-0092): archives this hand-kept card debt and creates the
  /// card-backed debt that takes its place. Returns that debt's id.
  Future<String> followCard(Debt debt, String accountId) async {
    final body = await _send(
      'POST',
      '${_debt(debt.id)}/follow-card',
      {'accountId': accountId, 'version': debt.version},
      bump: true,
      idempotent: true,
    );
    final created = body?.objectOrNull('debt');
    if (created == null) throw const AppError.unexpected();
    return created.string('id');
  }

  Future<void> create(DebtForm form) =>
      _send('POST', '/api/debts', createDebtBody(form), bump: true, idempotent: true);

  /// Sends the patch, or nothing when nothing changed. Returns the patch sent, or null.
  Future<Map<String, Object?>?> update(Debt original, DebtForm form) async {
    final patch = debtPatch(original, form);
    if (patchIsEmpty(patch)) return null;
    await _send('PATCH', _debt(original.id), patch, bump: true);
    return patch;
  }

  /// Answers what the rest of a bill above the minimum is (ADR-0047): the parts named, and
  /// whatever is left counted as extra.
  Future<void> answerSplit(
    Debt debt, {
    String escrow = '',
    String insurance = '',
    String fees = '',
  }) => _send(
    'PATCH',
    _debt(debt.id),
    splitAnswerBody(debt.version, escrow: escrow, insurance: insurance, fees: fees),
    bump: true,
  );

  /// Logs a payment, returning the split **the server** recorded. Writes no transaction and moves
  /// no account balance (ADR-0035).
  Future<DebtPayment> logPayment(Debt debt, PaymentForm form) async {
    final body = await _send(
      'POST',
      '${_debt(debt.id)}/payments',
      logPaymentBody(form),
      bump: true,
      idempotent: true,
    );
    if (body == null) throw const AppError.unexpected();
    try {
      return DebtPayment.fromJson(body);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// Records a payment from a row already in the ledger (#170): the payment names the row and
  /// writes nothing more. Returns the payment's id and version, for counting it toward a planned
  /// extra afterwards.
  Future<({String id, int version})> logFromRow(Debt debt, PaymentForm form) async {
    final body = await _send(
      'POST',
      '${_debt(debt.id)}/payments',
      logPaymentBody(form),
      bump: true,
      idempotent: true,
    );
    if (body == null) throw const AppError.unexpected();
    try {
      return (id: body.string('id'), version: body.integer('version'));
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// Counts a payment toward a planned extra ([plannedExtraId] and its [part]), or stops counting
  /// it (both null): a correction that changes nothing else. Returns the new version.
  Future<int> countTowardPlannedExtra(
    String debtId,
    String paymentId,
    int version, {
    String? plannedExtraId,
    String? part,
  }) async {
    final body = await _send(
      'PATCH',
      '${_debt(debtId)}/payments/${Uri.encodeComponent(paymentId)}',
      {'version': version, 'plannedExtraId': plannedExtraId, 'plannedExtraPart': part},
      bump: true,
    );
    if (body == null) throw const AppError.unexpected();
    try {
      return body.integer('version');
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// Removes a payment (#170: from the row it names). The debt's balance moves back; a row the
  /// payment only names stays, and nothing in an account moves.
  Future<void> removePayment(String debtId, String paymentId) => _send(
    'DELETE',
    '${_debt(debtId)}/payments/${Uri.encodeComponent(paymentId)}',
    null,
    bump: true,
  );

  /// What logging [amount] **would** record, writing nothing — so nothing re-reads after it.
  /// Read strictly: anything not shaped like a preview is no preview.
  Future<PaymentPreview> preview(Debt debt, String amount, CalendarDate paidDate) async {
    final body = await _send(
      'POST',
      '${_debt(debt.id)}/payments/preview',
      previewBody(amount, paidDate),
      bump: false,
    );
    if (body == null) throw const AppError.unexpected();
    try {
      return PaymentPreview.fromJson(body);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// Confirms or corrects the balance from a statement: the anchor, and a correction row when the
  /// figure disagrees with the arithmetic.
  Future<void> confirmBalance(Debt debt, Map<String, Object?> body) =>
      _send('POST', '${_debt(debt.id)}/balance', body, bump: true);

  /// Adds an old statement: what the debt owed on an earlier date. **It never changes today's
  /// balance or the plan** — only how far back the history reaches. The balance is sent as the
  /// string typed (ADR-0006). The server refuses a date that is not before the current balance's, a
  /// card-ledger debt (`409 debt-balance-from-account`) and a debt past its limit (`409
  /// past-balance-limit-reached`).
  Future<void> addPastBalance(Debt debt, PastBalanceForm form) => _send(
    'POST',
    '${_debt(debt.id)}/past-balances',
    pastBalanceBody(form),
    bump: true,
    idempotent: true,
  );

  /// Removes an old statement. Only one the server marked `removable`; anything else is `409`.
  Future<void> removePastBalance(Debt debt, String anchorId) => _send(
    'DELETE',
    '${_debt(debt.id)}/past-balances/${Uri.encodeComponent(anchorId)}',
    null,
    bump: true,
  );

  /// Removes one change of terms; the terms fall back to the row before it. The first row stays
  /// (`409 terms-first-row-required`) and a paid-off debt's terms are left alone (`409
  /// debt-paid-off`).
  Future<void> removeTerms(Debt debt, String termsId) =>
      _send('DELETE', '${_debt(debt.id)}/terms/${Uri.encodeComponent(termsId)}', null, bump: true);

  /// Adds a planned extra: this month or later (`422 planned-extra-month-past`), for a debt or, with
  /// no debt id, for *Let the plan decide*. Members write; the server refuses a `VIEWER`.
  Future<void> createPlannedExtra(PlannedExtraForm form) =>
      _send('POST', '/api/debt-plan/planned-extras', createPlannedExtraBody(form), bump: true);

  /// Sends the patch, or nothing when nothing changed. Returns whether anything was sent.
  Future<bool> updatePlannedExtra(PlannedExtra row, PlannedExtraForm form) async {
    final patch = updatePlannedExtraBody(row, form);
    if (patchIsEmpty(patch)) return false;
    await _send(
      'PATCH',
      '/api/debt-plan/planned-extras/${Uri.encodeComponent(row.id)}',
      patch,
      bump: true,
    );
    return true;
  }

  /// Deletes a planned extra, a past one too. Payments counted toward it stay, unlinked.
  Future<void> deletePlannedExtra(PlannedExtra row) => _send(
    'DELETE',
    '/api/debt-plan/planned-extras/${Uri.encodeComponent(row.id)}',
    null,
    bump: true,
  );

  /// The plan: a strategy, the whole custom order, or the monthly amount — with its version, so
  /// two members editing it collide rather than one silently winning.
  Future<void> updatePlan(Map<String, Object?> body) =>
      _send('PUT', '/api/debt-plan', body, bump: true);
}

final debtWriterProvider = Provider<DebtWriter>(DebtWriter.new);
