import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:budget_owl/features/bank/presentation/bank_check_text.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/year_month.dart';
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

/// The short word on a tab: Metals, Property, Vehicles, Other.
String tabLabel(AppLocalizations l, String kind) => switch (kind) {
  'PRECIOUS_METAL' => l.assets_tabs_metals,
  'PROPERTY' => l.assets_tabs_property,
  'VEHICLE' => l.assets_tabs_vehicles,
  'INVESTMENT' => l.assets_tabs_investments,
  _ => l.assets_tabs_other,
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

/// "2 hours" from seconds, the web's `duration`.
String _age(AppLocalizations l, int seconds) {
  final minutes = (seconds / 60).ceil().clamp(1, 1 << 30);
  if (minutes < 60) return minutes == 1 ? l.duration_minute : l.duration_minutes('$minutes');
  final hours = (minutes / 60).ceil();
  return hours == 1 ? l.duration_hour : l.duration_hours('$hours');
}

/// Where the value came from, and how old it is.
String valueSource(BuildContext context, Asset asset, DateTime now) {
  final l = context.l10n;
  if (asset.isLive) {
    final price = asset.price;
    if (price == null) return l.assets_noPriceYet;
    final amount = _money(context, price.price, price.currency);
    final seconds = now.toUtc().difference(price.takenAt.toUtc()).inSeconds;
    if (seconds < 24 * 3600) return l.assets_spotAgo(amount, _age(l, seconds < 60 ? 60 : seconds));
    return l.assets_spotOn(amount, context.date(CalendarDate.of(price.takenAt.toLocal())));
  }
  if (asset.fromHoldings) {
    // Valued from what it holds (#99): whether every holding has a price, or none yet.
    final unpriced = asset.unpricedPositions ?? 0;
    if (unpriced == 1) return l.assets_invest_unpricedOne;
    if (unpriced > 1) return l.assets_invest_unpriced('$unpriced');
    if (asset.valueAsOf == null) {
      return asset.value == null ? l.assets_invest_noneYet : l.assets_invest_fromHoldings;
    }
  }
  final estimated = estimateText(context, asset);
  if (estimated != null) return estimated;
  final asOf = asset.valueAsOf;
  if (asOf == null) return l.assets_noValue;
  if (asset.valueSource == 'INDEX') {
    // An estimate, said as one, with the area and the quarter it comes from (#150).
    final place = asset.homeIndex?.placeName;
    final period = asset.homeIndex?.period;
    return place != null && period != null
        ? l.assets_index_estimated(place, quarterText(period))
        : l.assets_index_estimatedOn(context.date(CalendarDate.parse(asOf)));
  }
  if (asset.valueSource == 'BANK') {
    // A market value the bank reported (rule 32a); sourceLines adds when the bank was reached.
    return l.bank_check_figure(context.date(CalendarDate.parse(asOf)));
  }
  return l.assets_updated(monthText(asOf.substring(0, 7), context.localeName));
}

/// Where the value came from, one fact a line. A value from the bank says the day of the bank's
/// figure and, apart, when Budget Owl last reached the bank (#174); anything else is one line.
List<String> sourceLines(BuildContext context, Asset asset, DateTime now) {
  final asOf = asset.valueAsOf;
  if (asset.valueSource == 'BANK' && asOf != null) {
    return bankLines(
      context,
      figureDay: CalendarDate.parse(asOf),
      check: asset.bankCheck,
      now: now,
    );
  }
  return [valueSource(context, asset, now)];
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

/// `2026-Q3` → `2026 Q3`, as the screen says a quarter.
String quarterText(String period) => period.replaceFirst('-', ' ');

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

/// "79.88 g, purity 0.9167 · Gold", or null for anything that is not a metal holding.
String? holdingText(BuildContext context, Asset asset) {
  final l = context.l10n;
  final metal = asset.metal;
  final quantity = asset.quantity;
  if (metal == null || quantity == null) return null;
  final purity = trimDecimal(asset.purity ?? '');
  final held = asset.unit == 'GRAM'
      ? l.assets_holdingGrams(trimDecimal(quantity), purity)
      : l.assets_holdingOunces(trimDecimal(quantity), purity);
  return '$held · ${metalLabel(l, metal)}';
}

/// The equity line, or why there is none; null when the asset secures no debt.
String? equityText(BuildContext context, Asset asset) {
  final l = context.l10n;
  final debt = asset.debtName;
  if (asset.debtId == null || debt == null) return null;
  final owed = asset.debtBalance == null
      ? ''
      : _money(context, asset.debtBalance!, asset.debtCurrency ?? asset.currency);
  final equity = asset.equity;
  if (equity != null) return l.assets_equity(_money(context, equity, asset.currency), owed, debt);
  return asset.equityReason == 'currency-differs'
      ? l.assets_equityCurrency(owed, debt)
      : l.assets_equityNoValue(owed, debt);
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

/// The way in to an estimate a row offers (#173), or null: a car with its details but no estimate,
/// and a home not following house prices while the index is on and downloaded. Writers only; the
/// caller asks only for an asset not sold.
String? estimatePrompt(BuildContext context, Asset asset, HousePriceIndex? index) {
  final l = context.l10n;
  if (asset.kind == 'VEHICLE') {
    return asset.vehicle != null && asset.estimate != 'DEPRECIATION'
        ? l.assets_vehicle_prompt
        : null;
  }
  final available = index != null && index.enabled && index.isLoaded;
  return asset.kind == 'PROPERTY' && !asset.followsIndex && available
      ? l.assets_index_follow
      : null;
}
