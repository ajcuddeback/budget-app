import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart' show wireMoney;
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// How full a limit is, against the household's thresholds (#64, #31). A value this phone does not
/// know reads as [none]: no note is ever invented.
enum UsageLevel {
  none,
  note,
  warning,
  high;

  static UsageLevel fromWire(String? wire) => switch (wire) {
    'NOTE' => note,
    'WARNING' => warning,
    'HIGH' => high,
    _ => none,
  };
}

/// How much of a credit limit is used (money-flow.md, "Credit limits and usage"): the one shape a
/// card's page, the accounts list, a debt's page and the household's total share, as on the web.
/// Every figure is the server's; the phone only words it.
final class CreditUsage {
  const CreditUsage({
    required this.owed,
    required this.creditLimit,
    required this.available,
    required this.utilization,
    required this.level,
    required this.levelPercent,
  });

  factory CreditUsage.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return CreditUsage(
      owed: wireMoney(json.string('owed'), currency, 'owed'),
      creditLimit: wireMoney(json.string('creditLimit'), currency, 'creditLimit'),
      available: wireMoney(json.string('available'), currency, 'available'),
      utilization: json.string('utilization'),
      level: UsageLevel.fromWire(json.stringOrNull('level')),
      levelPercent: json['levelPercent'] == null ? null : json.integer('levelPercent'),
    );
  }

  static CreditUsage? fromJsonOrNull(JsonMap json, String key) {
    final usage = json.objectOrNull(key);
    return usage == null ? null : CreditUsage.fromJson(usage);
  }

  /// Positive while it owes; negative in credit.
  final Money owed;
  final Money creditLimit;

  /// The limit less what is owed: negative when over the limit.
  final Money available;

  /// Owed ÷ limit to four places (`"0.3450"`), above 1 when over the limit.
  final String utilization;
  final UsageLevel level;

  /// The threshold [level] is above, a whole percentage, or null for none.
  final int? levelPercent;

  bool get overLimit => available.amount.sign < 0;
}

/// When the household's notes appear: whole percentages of a limit, each above the last.
final class UsageThresholds {
  const UsageThresholds({
    required this.warningsOn,
    required this.notePercent,
    required this.warningPercent,
    required this.highPercent,
  });

  factory UsageThresholds.fromJson(JsonMap json) => UsageThresholds(
    warningsOn: json.boolean('warningsOn'),
    notePercent: json.integer('notePercent'),
    warningPercent: json.integer('warningPercent'),
    highPercent: json.integer('highPercent'),
  );

  final bool warningsOn;
  final int notePercent;
  final int warningPercent;
  final int highPercent;

  Map<String, Object> toJson() => {
    'warningsOn': warningsOn,
    'notePercent': notePercent,
    'warningPercent': warningPercent,
    'highPercent': highPercent,
  };
}

/// One currency's cards with a limit, taken together. Never summed across currencies.
final class UsageTotal {
  const UsageTotal({required this.usage, required this.cardCount});

  final CreditUsage usage;
  final int cardCount;
}

/// `GET /api/card-usage`.
final class HouseholdCardUsage {
  const HouseholdCardUsage({required this.thresholds, required this.byCard, required this.totals});

  factory HouseholdCardUsage.fromJson(JsonMap json) => HouseholdCardUsage(
    thresholds: UsageThresholds.fromJson(json.object('thresholds')),
    byCard: {
      for (final card in json.objects('cards'))
        card.string('accountId'): CreditUsage.fromJson(card.object('usage')),
    },
    totals: [
      for (final total in json.objects('totals'))
        UsageTotal(
          usage: CreditUsage.fromJson(total.object('usage')),
          cardCount: total.integer('cardCount'),
        ),
    ],
  );

  final UsageThresholds thresholds;

  /// Each card with a limit, by account id, archived ones included.
  final Map<String, CreditUsage> byCard;

  /// One per currency, open cards only, the household's base currency first.
  final List<UsageTotal> totals;

  /// The total in [currency], when it is made of two or more cards: one card's would repeat it.
  CreditUsage? totalIn(String currency) {
    for (final total in totals) {
      if (total.usage.creditLimit.currency == currency && total.cardCount > 1) {
        return total.usage;
      }
    }
    return null;
  }
}

/// `GET /api/card-usage`. A server a release behind answers 404, and the screens show what they
/// did before: this is never a screen's own error.
final class CardUsageResource extends CachedResource<HouseholdCardUsage> {
  @override
  String get path => '/api/card-usage';

  @override
  HouseholdCardUsage decode(JsonMap json) => HouseholdCardUsage.fromJson(json);
}

final cardUsageProvider =
    NotifierProvider.autoDispose<CardUsageResource, Snapshot<HouseholdCardUsage>>(
      CardUsageResource.new,
    );

/// Moves the thresholds for everyone in the household. `OWNER` or `MEMBER`; nothing is queued.
final class CardUsageWriter {
  CardUsageWriter(this._ref);

  final Ref _ref;

  Future<void> setThresholds(UsageThresholds thresholds) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write('PUT', '/api/card-usage/thresholds', body: thresholds.toJson());
    _ref.read(dataRevisionProvider.notifier).bump();
  }
}

final cardUsageWriterProvider = Provider<CardUsageWriter>(CardUsageWriter.new);
