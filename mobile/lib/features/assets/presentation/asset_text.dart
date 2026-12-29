import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// The asset screens' sentences, the web's `asset-text.ts`: each from the server's figures, none
/// worked out here.

String kindLabel(AppLocalizations l, String kind) => switch (kind) {
  'PROPERTY' => l.assets_kind_PROPERTY,
  'VEHICLE' => l.assets_kind_VEHICLE,
  'PRECIOUS_METAL' => l.assets_kind_PRECIOUS_METAL,
  'INVESTMENT' => l.assets_kind_INVESTMENT,
  _ => l.assets_kind_OTHER,
};

String metalLabel(AppLocalizations l, String metal) => switch (metal) {
  'GOLD' => l.assets_metal_GOLD,
  'SILVER' => l.assets_metal_SILVER,
  'PLATINUM' => l.assets_metal_PLATINUM,
  _ => l.assets_metal_PALLADIUM,
};

String unitLabel(AppLocalizations l, String unit) =>
    unit == 'GRAM' ? l.assets_unit_GRAM : l.assets_unit_TROY_OUNCE;

String _money(BuildContext context, String wire, String currency) =>
    context.money(Money.fromWire(wire, currency));

/// The card's source line, always in words (#180): *Your value · Aug 15*, *Estimate · Nov 2*
/// (with its Estimate chip), *Live price · 3:12 PM*, *From your bank · Dec 26*. A day of another
/// year carries its year. The web's `sourceLine`.
typedef SourceText = ({String text, bool estimate});

SourceText sourceLine(BuildContext context, Asset asset, DateTime now) {
  final l = context.l10n;
  final locale = context.localeName;
  SourceText plain(String text) => (text: text, estimate: false);
  String day(CalendarDate d) {
    final at = DateTime.utc(d.year, d.month, d.day);
    return (d.year == now.toLocal().year ? DateFormat.MMMd(locale) : DateFormat.yMMMd(locale))
        .format(at);
  }

  if (asset.isLive) {
    final price = asset.price;
    if (price == null) return plain(l.assets_noPriceYet);
    final recent = now.toUtc().difference(price.takenAt.toUtc()).inHours < 24;
    return plain(
      l.assets_source_live(
        recent
            ? DateFormat.jm(locale).format(price.takenAt.toLocal())
            : day(CalendarDate.of(price.takenAt.toLocal())),
      ),
    );
  }
  if (asset.fromHoldings) {
    // Valued from what it holds (#99): whether every holding has a price, or none yet.
    final unpriced = asset.unpricedPositions ?? 0;
    if (unpriced == 1) return plain(l.assets_invest_unpricedOne);
    if (unpriced > 1) return plain(l.assets_invest_unpriced('$unpriced'));
    if (asset.valueAsOf == null) {
      return plain(asset.value == null ? l.assets_invest_noneYet : l.assets_invest_fromHoldings);
    }
  }
  final asOf = asset.valueAsOf;
  if (asOf == null) return plain(l.assets_noValue);
  final date = day(CalendarDate.parse(asOf));
  return switch (asset.valueSource) {
    'BANK' => plain(l.assets_source_bank(date)),
    'INDEX' || 'ESTIMATE' => (text: l.assets_source_estimate(date), estimate: true),
    _ => plain(l.assets_source_yours(date)),
  };
}

/// What the source line cannot say: a bank that cannot be reached now (#174), and a home following
/// the house price index that is waiting for newer figures or was held back (#150).
List<String> sourceNotes(BuildContext context, Asset asset) {
  final l = context.l10n;
  final check = asset.valueSource == 'BANK' ? asset.bankCheck : null;
  final at = check?.checkedAt;
  return [
    if (check != null && check.failing && at == null) l.bank_check_failingNever,
    if (check != null && check.failing && at != null)
      l.bank_check_failing(context.date(CalendarDate.of(at.toLocal()))),
    ?homeIndexText(context, asset),
  ];
}

/// The card's one meta line: "79.88 g of gold" for a metal holding, "Vehicle · tied to the Car
/// loan" for anything securing a debt, else what it is: "Home", "Other". The web's `metaLine`.
String metaLine(AppLocalizations l, Asset asset) {
  if (asset.kind == 'PRECIOUS_METAL') {
    final metal = asset.metal;
    final quantity = asset.quantity;
    if (metal == null || quantity == null) return l.assets_kind_PRECIOUS_METAL;
    final name = switch (metal) {
      'GOLD' => l.assets_metalName_GOLD,
      'SILVER' => l.assets_metalName_SILVER,
      'PLATINUM' => l.assets_metalName_PLATINUM,
      _ => l.assets_metalName_PALLADIUM,
    };
    return asset.unit == 'GRAM'
        ? l.assets_meta_grams(trimDecimal(quantity), name)
        : l.assets_meta_ounces(trimDecimal(quantity), name);
  }
  final noun = switch (asset.kind) {
    'PROPERTY' => l.assets_noun_PROPERTY,
    'VEHICLE' => l.assets_noun_VEHICLE,
    'INVESTMENT' => l.assets_noun_INVESTMENT,
    _ => l.assets_noun_OTHER,
  };
  final debt = asset.debtName;
  return asset.debtId != null && debt != null ? l.assets_meta_tied(noun, debt) : noun;
}

/// The lines under a card securing a debt: what is still owed, with the minus it takes off (a
/// sign, not a sum), and what is yours outright, the server's equity; or why there is none.
typedef DebtLines = ({String owedLabel, Money? owed, Money? outright, String? why});

DebtLines? debtLines(AppLocalizations l, Asset asset) {
  final debt = asset.debtName;
  if (asset.debtId == null || debt == null) return null;
  final balance = asset.debtBalance;
  final equity = asset.equity;
  return (
    owedLabel: l.assets_debt_owed(debt),
    owed: balance == null
        ? null
        : Money.fromWire(
            balance.startsWith('-') ? balance.substring(1) : '-$balance',
            asset.debtCurrency ?? asset.currency,
          ),
    outright: equity == null ? null : Money.fromWire(equity, asset.currency),
    why: equity != null
        ? null
        : asset.equityReason == 'currency-differs'
        ? l.assets_debt_otherCurrency
        : l.assets_debt_noValue,
  );
}

/// A car on its depreciation curve (#151): "Estimated: bought for $32,000.00 in March 2023, about
/// 15% a year". Null with no estimate on, or from a server a release behind.
String? estimateText(BuildContext context, Asset asset) {
  final l = context.l10n;
  final v = asset.vehicle;
  final start = v?.estimateStartValue;
  final on = v?.estimateStartDate;
  final rate = v?.estimateRate;
  if (asset.estimate != 'DEPRECIATION' || start == null || on == null || rate == null) return null;
  final price = _money(context, start, asset.currency);
  final month = monthText(on.substring(0, 7), context.localeName);
  return v!.estimateFrom == 'VALUE'
      ? l.assets_estimated_value(price, month, trimDecimal(rate))
      : l.assets_estimated_purchase(price, month, trimDecimal(rate));
}

/// The line under a home that follows the house price index, when the value line does not already
/// say it: waiting for figures newer than its start, or held back. Null otherwise.
String? homeIndexText(BuildContext context, Asset asset) {
  final l = context.l10n;
  final index = asset.homeIndex;
  if (!asset.followsIndex || index == null) return null;
  if (index.heldBack) return l.assets_index_heldBack;
  if (asset.valueSource == 'INDEX') return null;
  final place = index.placeName;
  return place == null ? l.assets_index_waitingNoPlace : l.assets_index_waiting(place);
}

/// The debt page's line: "Home equity $142,000.00 · value $410,000.00, owed $268,000.00, …".
String? debtEquityText(BuildContext context, Asset asset) {
  final l = context.l10n;
  final equity = asset.equity;
  final value = asset.value;
  final owed = asset.debtBalance;
  if (equity == null || value == null || owed == null) return null;
  final e = _money(context, equity, asset.currency);
  final v = _money(context, value, asset.currency);
  final o = _money(context, owed, asset.debtCurrency ?? asset.currency);
  final asOf = asset.valueAsOf;
  return asOf == null
      ? l.debt_detail_equityLive(asset.name, e, v, o)
      : l.debt_detail_equity(
          asset.name,
          e,
          v,
          o,
          monthText(asOf.substring(0, 7), context.localeName),
        );
}

/// "62.2 g" or "1.5 troy oz": a quantity in the holding's unit, trailing zeros trimmed (string
/// surgery, never a parse).
String metalQuantityText(AppLocalizations l, String? unit, String quantity) => unit == 'GRAM'
    ? l.assets_entries_qtyGrams(trimDecimal(quantity))
    : l.assets_entries_qtyOunces(trimDecimal(quantity));

/// How much a holding would be short by, in the screen's words ("2 g", "5 shares"), for the
/// refusal's `{short}` (#90). Empty when the refusal names no shortfall, as an older server's does.
Map<String, String> shortfall(AppError? error, String Function(String quantity) say) =>
    switch (error?.params['short']) {
      final String short when short.isNotEmpty => {'short': say(short)},
      _ => const {},
    };

String entryKindLabel(AppLocalizations l, MetalEntryKind kind) => switch (kind) {
  MetalEntryKind.bought => l.assets_entries_kind_BOUGHT,
  MetalEntryKind.sold => l.assets_entries_kind_SOLD,
};
