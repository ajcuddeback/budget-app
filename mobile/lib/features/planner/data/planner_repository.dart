import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/goals/domain/goal.dart' show PlanStepPage;
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/domain/requests.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:meta/meta.dart';

/// The household's scenarios. No household id anywhere: the server resolves it from the caller's
/// membership (ADR-0017). The list, one scenario and a comparison share one rate limit (30 reads a
/// minute), so a `429` can come from any of them: the screens keep what they have and say so.

String _scenario(String id) => '/api/scenarios/${Uri.encodeComponent(id)}';

String _change(String scenarioId, String changeId) =>
    '${_scenario(scenarioId)}/changes/${Uri.encodeComponent(changeId)}';

/// `GET /api/scenarios?page=0&size=50`: at most 10 exist.
final class ScenariosResource extends CachedResource<ScenarioPage> {
  @override
  String get path => '/api/scenarios';

  @override
  Map<String, String> get query => const {'page': '0', 'size': '50'};

  @override
  ScenarioPage decode(JsonMap json) => ScenarioPage.fromJson(json);
}

final scenariosProvider = NotifierProvider.autoDispose<ScenariosResource, Snapshot<ScenarioPage>>(
  ScenariosResource.new,
);

/// `GET /api/scenarios/{id}`: the scenario with its changes.
final class ScenarioResource extends CachedResource<Scenario> {
  ScenarioResource(this.id);

  final String id;

  @override
  String get path => _scenario(id);

  @override
  Scenario decode(JsonMap json) => Scenario.fromJson(json);
}

final scenarioProvider = NotifierProvider.autoDispose
    .family<ScenarioResource, Snapshot<Scenario>, String>(ScenarioResource.new);

/// Which scenario and which month.
@immutable
final class ComparisonQuery {
  const ComparisonQuery(this.id, this.month);

  final String id;
  final YearMonth month;

  @override
  bool operator ==(Object other) =>
      other is ComparisonQuery && other.id == id && other.month == month;

  @override
  int get hashCode => Object.hash(id, month);
}

/// `GET /api/scenarios/{id}/comparison?month=`: one month, real beside scenario. Cached, so a train
/// ride shows the last comparison read, labelled with its age; never written to.
final class ComparisonResource extends CachedResource<Comparison> {
  ComparisonResource(this.comparisonQuery);

  final ComparisonQuery comparisonQuery;

  @override
  String get path => '${_scenario(comparisonQuery.id)}/comparison';

  @override
  Map<String, String> get query => {'month': comparisonQuery.month.wire};

  @override
  Comparison decode(JsonMap json) => Comparison.fromJson(json);
}

final comparisonProvider = NotifierProvider.autoDispose
    .family<ComparisonResource, Snapshot<Comparison>, ComparisonQuery>(ComparisonResource.new);

/// `GET /api/scenarios/{id}/months`: the next 12 months, real beside scenario (#86). Cached like
/// the comparison, and counted against the same rate limit.
final class RunResource extends CachedResource<ComparisonRun> {
  RunResource(this.id);

  final String id;

  @override
  String get path => '${_scenario(id)}/months';

  @override
  ComparisonRun decode(JsonMap json) => ComparisonRun.fromJson(json);
}

final runProvider = NotifierProvider.autoDispose
    .family<RunResource, Snapshot<ComparisonRun>, String>(RunResource.new);

/// Every write the Planner makes, each sent only when the last request reached the server and
/// **never queued**: a queued apply would confirm against a view that may be stale (planner.md,
/// UI). After a success every screen re-reads; the phone never patches a cached figure.
final class PlannerWriter {
  PlannerWriter(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  Future<JsonMap?> _write(String method, String path, {Object? body, bool bump = true}) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final result = await _api.write(method, path, body: body);
    if (bump) _ref.read(dataRevisionProvider.notifier).bump();
    return result;
  }

  /// Returns the new scenario's id. [copyOf] starts it from another scenario's changes.
  Future<String> create(String name, {String? copyOf}) async {
    final made = await _write(
      'POST',
      '/api/scenarios',
      body: createScenarioBody(name, copyOf: copyOf),
    );
    if (made == null) throw const AppError.unexpected();
    try {
      return made.string('id');
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  Future<void> rename(Scenario scenario, String name) =>
      _write('PATCH', _scenario(scenario.id), body: renameBody(name, scenario.version));

  /// Nothing live is touched.
  Future<void> delete(Scenario scenario) => _write('DELETE', _scenario(scenario.id));

  Future<void> addChange(
    String scenarioId, {
    required ChangeKind kind,
    required TargetType type,
    required Map<String, Object?> payload,
    String? targetId,
  }) => _write(
    'POST',
    '${_scenario(scenarioId)}/changes',
    body: createChangeBody(kind: kind, type: type, payload: payload, targetId: targetId),
  );

  /// Replaces what a change sets; it is re-made against the real item as it is now.
  Future<void> replaceChange(
    String scenarioId,
    ScenarioChange change,
    Map<String, Object?> payload,
  ) => _write('PATCH', _change(scenarioId, change.id), body: replaceChangeBody(payload));

  Future<void> removeChange(String scenarioId, ScenarioChange change) =>
      _write('DELETE', _change(scenarioId, change.id));

  /// Two calls, not atomic: one change per item, so a removal of an item that already has a change
  /// takes the earlier one out first. A failure between them leaves the item unchanged.
  Future<void> removeItem(
    String scenarioId, {
    required TargetType type,
    required String targetId,
    ScenarioChange? existing,
  }) async {
    if (existing != null) await _write('DELETE', _change(scenarioId, existing.id), bump: false);
    await addChange(
      scenarioId,
      kind: ChangeKind.remove,
      type: type,
      payload: const <String, Object?>{},
      targetId: targetId,
    );
  }

  /// The one write into the real plan. The server applies it through the live service, so the live
  /// validation, locks and `409`s all apply. A retry finds the change consumed and gets `404`.
  Future<void> apply(
    String scenarioId,
    ScenarioChange change,
    RealItem? live,
    CalendarDate today,
  ) => _write(
    'POST',
    '${_change(scenarioId, change.id)}/apply',
    body: applyBody(change, live, today),
  );
}

final plannerWriterProvider = Provider<PlannerWriter>(PlannerWriter.new);

/// Reads the real item a change is about, through the real endpoints: an edit's sheet starts from
/// it so only what differs is sent, and the apply confirmation shows its value now and the
/// `version` the apply carries. Read-only; a `404` means it is gone.
final realItemReader = Provider<Future<RealItem> Function(TargetType, String?, YearMonth)>((ref) {
  return (type, id, month) async {
    final api = ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final encoded = Uri.encodeComponent(id ?? '');
    try {
      switch (type) {
        case TargetType.bill:
          return RealItem.fromJson(
            type,
            await api.getJson('/api/bills/$encoded', query: {'period': month.wire}),
          );
        case TargetType.income:
          return RealItem.fromJson(
            type,
            await api.getJson('/api/income/$encoded', query: {'period': month.wire}),
          );
        case TargetType.envelope:
          return RealItem.fromJson(type, await api.getJson('/api/envelopes/$encoded'));
        case TargetType.debtPlan:
          return RealItem.fromPlan(await api.getJson('/api/debt-plan'));
        case TargetType.goal:
          // What the plan has in force the month the change starts from: the goal, and its steps
          // (the first page, and the last when there are more: at most 240 steps exist).
          final goal = await api.getJson('/api/goals/$encoded');
          final first = await api.getJson(
            '/api/goals/$encoded/contribution-plan',
            query: const {'page': '0', 'size': '100'},
          );
          final steps = [for (final s in PlanStepPage.fromJson(first).content) s];
          final pages = first.integer('totalPages');
          if (pages > 1) {
            final last = await api.getJson(
              '/api/goals/$encoded/contribution-plan',
              query: {'page': '${pages - 1}', 'size': '100'},
            );
            steps.addAll(PlanStepPage.fromJson(last).content);
          }
          return RealItem.fromGoal(
            goal,
            stepInForce([
              for (final s in steps) (fromPeriod: s.fromPeriod, monthlyAmount: s.monthlyAmount),
            ], month.wire),
            month.wire,
          );
      }
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  };
});
