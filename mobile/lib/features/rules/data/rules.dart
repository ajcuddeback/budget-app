import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// How a rule's text is compared with a row's payee: ignoring case, never as a pattern.
const ruleMatchKinds = ['CONTAINS', 'STARTS_WITH', 'EXACT'];

/// The web key that names a match kind, for `context.message`.
String matchKindKey(String kind) => switch (kind) {
  'STARTS_WITH' => 'rules.kind.STARTS_WITH',
  'EXACT' => 'rules.kind.EXACT',
  _ => 'rules.kind.CONTAINS',
};

/// The latest *Apply to past rows* not undone.
final class RuleRun {
  const RuleRun({required this.id, required this.filed, required this.createdAt});

  factory RuleRun.fromJson(JsonMap json) => RuleRun(
    id: json.string('id'),
    filed: json.integer('filed'),
    createdAt: json.string('createdAt'),
  );

  final String id;
  final int filed;
  final String createdAt;
}

/// One rule, as `GET /api/rules` sends it (transaction-rules.md, API). Amounts stay the strings
/// the server sent (ADR-0006), and are sizes rather than signs.
final class Rule {
  const Rule({
    required this.id,
    required this.matchKind,
    required this.matchText,
    required this.categoryArchived,
    required this.version,
    this.accountId,
    this.accountName,
    this.amountMin,
    this.amountMax,
    this.categoryId,
    this.categoryName,
    this.renameTo,
    this.lastRun,
    this.investmentId,
    this.investmentName,
  });

  factory Rule.fromJson(JsonMap json) {
    final run = json.objectOrNull('lastRun');
    return Rule(
      id: json.string('id'),
      matchKind: json.string('matchKind'),
      matchText: json.stringOrNull('matchText') ?? '',
      accountId: json.stringOrNull('accountId'),
      accountName: json.stringOrNull('accountName'),
      amountMin: json.stringOrNull('amountMin'),
      amountMax: json.stringOrNull('amountMax'),
      categoryId: json.stringOrNull('categoryId'),
      categoryName: json.stringOrNull('categoryName'),
      categoryArchived: json.booleanOr('categoryArchived', fallback: false),
      renameTo: json.stringOrNull('renameTo'),
      lastRun: run == null ? null : RuleRun.fromJson(run),
      version: json.integer('version'),
      // Absent from a server older than #161.
      investmentId: json.stringOrNull('investmentId'),
      investmentName: json.stringOrNull('investmentName'),
    );
  }

  final String id;
  final String matchKind;

  /// From a bank file or typed: any script, so it is drawn in its own direction.
  final String matchText;
  final String? accountId;
  final String? accountName;
  final String? amountMin;
  final String? amountMax;
  final String? categoryId;
  final String? categoryName;

  /// Its category is archived: it still matches and renames, and files nothing until restored.
  final bool categoryArchived;
  final String? renameTo;
  final RuleRun? lastRun;
  final int version;

  /// #161: files a matching row as money moved to or from this investment.
  final String? investmentId;
  final String? investmentName;
}

/// The "File under" field's value for an investment rather than a category (#161).
const ruleMovePrefix = 'move:';

/// `GET /api/rules`: every rule, in the order they are tried. The server caps them, so one page.
final class RulesResource extends CachedResource<List<Rule>> {
  @override
  String get path => '/api/rules';

  @override
  List<Rule> decode(JsonMap json) => [
    for (final rule in json.objects('content')) Rule.fromJson(rule),
  ];
}

final rulesProvider = NotifierProvider.autoDispose<RulesResource, Snapshot<List<Rule>>>(
  RulesResource.new,
);

/// What the rule form holds: every field a string, `''` for none.
final class RuleForm {
  const RuleForm({
    required this.matchKind,
    required this.matchText,
    this.accountId = '',
    this.amountMin = '',
    this.amountMax = '',
    this.categoryId = '',
    this.renameTo = '',
  });

  final String matchKind;
  final String matchText;
  final String accountId;
  final String amountMin;
  final String amountMax;
  final String categoryId;
  final String renameTo;

  /// Whether it does anything: a rule files under a category, renames, or both.
  bool get acts => categoryId.isNotEmpty || renameTo.trim().isNotEmpty;
}

/// The request body: trimmed, and a blank field left out so the server reads it as none. Amounts
/// are sent as the strings typed, never parsed.
Map<String, Object?> ruleBody(RuleForm form) {
  String? optional(String value) {
    final trimmed = value.trim();
    return trimmed.isEmpty ? null : trimmed;
  }

  return {
    'matchKind': form.matchKind,
    'matchText': form.matchText.trim(),
    'accountId': ?optional(form.accountId),
    'amountMin': ?optional(form.amountMin),
    'amountMax': ?optional(form.amountMax),
    if (!form.categoryId.startsWith(ruleMovePrefix)) 'categoryId': ?optional(form.categoryId),
    if (form.categoryId.startsWith(ruleMovePrefix))
      'investmentId': form.categoryId.substring(ruleMovePrefix.length),
    'renameTo': ?optional(form.renameTo),
  };
}

/// The ids in order with the rule at [index] moved by [delta]; unchanged at either end.
List<String> movedIds(List<Rule> rules, int index, int delta) {
  final ids = [for (final rule in rules) rule.id];
  final target = index + delta;
  if (index < 0 || index >= ids.length || target < 0 || target >= ids.length) return ids;
  final held = ids[index];
  ids[index] = ids[target];
  ids[target] = held;
  return ids;
}

/// What *Apply to past rows* would file. Writes nothing.
final class ApplyPreview {
  const ApplyPreview({
    required this.count,
    required this.more,
    required this.limit,
    required this.rows,
  });

  factory ApplyPreview.fromJson(JsonMap json) => ApplyPreview(
    count: json.integer('count'),
    more: json.boolean('more'),
    limit: json.integer('limit'),
    rows: [
      for (final row in json.objects('rows'))
        (
          date: row.string('date'),
          amount: row.string('amount'),
          payee: row.stringOrNull('payeeName'),
        ),
    ],
  );

  final int count;
  final bool more;
  final int limit;
  final List<({String date, String amount, String? payee})> rows;
}

/// Every write the Rules screen makes — `TransactionsWriter`'s pattern: sent only when the last
/// request reached the server, never queued, and followed by every screen re-reading.
final class RulesWriter {
  RulesWriter(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  Future<JsonMap?> _write(String method, String path, [Object? body]) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final result = await _api.write(method, path, body: body);
    _ref.read(dataRevisionProvider.notifier).bump();
    return result;
  }

  static String _one(String id) => '/api/rules/${Uri.encodeComponent(id)}';

  Future<void> create(RuleForm form) => _write('POST', '/api/rules', ruleBody(form));

  Future<void> replace(Rule rule, RuleForm form) =>
      _write('PATCH', _one(rule.id), {...ruleBody(form), 'version': rule.version});

  Future<void> remove(Rule rule) => _write('DELETE', _one(rule.id));

  /// Every rule's id, in the new order. A list that no longer matches is `409 stale-version`.
  Future<void> reorder(List<String> ids) => _write('PUT', '/api/rules/order', {'ids': ids});

  /// A `POST` that writes nothing, so it is sent without bumping the revision.
  Future<ApplyPreview> previewApply(Rule rule) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final json = await _api.write('POST', '${_one(rule.id)}/apply-preview');
    return ApplyPreview.fromJson(json ?? const {});
  }

  /// How many rows it filed, and the run to undo (none when it filed nothing).
  Future<({String? runId, int filed})> apply(Rule rule) async {
    final json = await _write('POST', '${_one(rule.id)}/apply');
    return (runId: json?.stringOrNull('id'), filed: json?.integer('filed') ?? 0);
  }

  Future<({int restored, int leftAlone})> undo(String runId) async {
    final json = await _write('POST', '/api/rule-runs/${Uri.encodeComponent(runId)}/undo');
    return (restored: json?.integer('restored') ?? 0, leftAlone: json?.integer('leftAlone') ?? 0);
  }
}

final rulesWriterProvider = Provider<RulesWriter>(RulesWriter.new);

/// What "Create a rule" on a transaction fills in.
final class RuleDraft {
  const RuleDraft({required this.matchText, this.categoryId});

  final String matchText;
  final String? categoryId;
}
