import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/advice/domain/advice.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// `GET /api/periods/{period}/advice` — Over by and the tips (money-flow.md; #30, #31). Any member
/// may read it. A server a release behind answers `404`, and the screens then show neither: they
/// never depend on it.
final class AdviceResource extends CachedResource<MoneyAdvice> {
  AdviceResource(this.period);

  final YearMonth period;

  @override
  String get path => '/api/periods/${period.wire}/advice';

  @override
  MoneyAdvice decode(JsonMap json) => MoneyAdvice.fromJson(json);
}

final adviceProvider = NotifierProvider.autoDispose
    .family<AdviceResource, Snapshot<MoneyAdvice>, YearMonth>(AdviceResource.new);

/// Dismissing a tip: the one write here, and it moves no money. The server refuses it to a
/// `VIEWER`, and accepts only a key it is offering now.
final class AdviceWriter {
  AdviceWriter(this._ref);

  final Ref _ref;

  /// `POST /api/tips/dismissals` — hides the tip for the whole household.
  Future<void> dismiss(String key) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write('POST', '/api/tips/dismissals', body: {'key': key});
    _ref.read(dataRevisionProvider.notifier).bump();
  }
}

final adviceWriterProvider = Provider<AdviceWriter>(AdviceWriter.new);
