import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/shared/figures.dart';

/// A car's details and its estimated value (#151, assets.md "Vehicle value"), the web's
/// `vehicle-form.ts`. Amounts and the rate stay strings (ADR-0006); a model year is a whole
/// number, not money. The VIN is never here whole: the server sends only its last six characters.

/// What a car is and how its value is estimated, as the server sends it.
final class VehicleDetails {
  const VehicleDetails({
    this.modelYear,
    this.make,
    this.model,
    this.trim,
    this.vinEnding,
    this.purchasePrice,
    this.purchaseDate,
    this.boughtNew,
    this.newCarFirstYear = false,
    this.estimateRate,
    this.estimateFrom,
    this.estimateStartValue,
    this.estimateStartDate,
    this.estimateShowsFrom,
  });

  factory VehicleDetails.fromJson(JsonMap json) {
    final from = json.stringOrNull('estimateFrom');
    return VehicleDetails(
      modelYear: json['modelYear'] == null ? null : json.integer('modelYear'),
      make: json.stringOrNull('make'),
      model: json.stringOrNull('model'),
      trim: json.stringOrNull('trim'),
      vinEnding: json.stringOrNull('vinEnding'),
      purchasePrice: json.amountOrNull('purchasePrice'),
      purchaseDate: json.stringOrNull('purchaseDate'),
      boughtNew: json['boughtNew'] == null ? null : json.boolean('boughtNew'),
      newCarFirstYear: json.booleanOr('newCarFirstYear', fallback: false),
      estimateRate: json.stringOrNull('estimateRate'),
      // A start this build does not know reads as none, rather than refusing the car.
      estimateFrom: estimateStarts.contains(from) ? from : null,
      estimateStartValue: json.amountOrNull('estimateStartValue'),
      estimateStartDate: json.stringOrNull('estimateStartDate'),
      estimateShowsFrom: json.stringOrNull('estimateShowsFrom'),
    );
  }

  final int? modelYear;
  final String? make;
  final String? model;
  final String? trim;
  final String? vinEnding;
  final String? purchasePrice;
  final String? purchaseDate;

  /// What the household said; null when it did not say.
  final bool? boughtNew;

  /// Whether the curve's first year is a new car's bigger drop, as the server worked it out.
  final bool newCarFirstYear;

  /// Percent a year, `"15.0"`. Kept while the estimate is off.
  final String? estimateRate;

  /// `PURCHASE` or `VALUE`.
  final String? estimateFrom;
  final String? estimateStartValue;
  final String? estimateStartDate;

  /// While the estimate is on but the value shown is still a typed one, the day the estimate takes
  /// over. Absent from a server a release behind.
  final String? estimateShowsFrom;

  /// "2021 Honda Civic EX", or null with nothing to say.
  String? get title {
    final parts = [
      if (modelYear != null) '$modelYear',
      for (final part in [make, model, trim])
        if (part != null && part.isNotEmpty) part,
    ];
    return parts.isEmpty ? null : parts.join(' ');
  }
}

const List<String> estimateStarts = ['PURCHASE', 'VALUE'];

/// New, used, or not said: the server works "not said" out from the model year.
enum Condition { unknown, bought, used }

/// The default yearly drop (ADR-0073).
const String defaultRate = '15';

final RegExp _vin = RegExp(r'^[A-HJ-NPR-Z0-9]{17}$');

/// As the server reads one: spaces round it dropped, letters upper-cased.
String normalizeVin(String typed) => typed.trim().toUpperCase();

/// 17 characters, digits and capitals without I, O or Q.
bool isVin(String typed) => _vin.hasMatch(normalizeVin(typed));

/// A model year from 1900 to 2100, or empty.
bool isModelYear(String typed) {
  final text = typed.trim();
  if (text.isEmpty) return true;
  if (!RegExp(r'^\d{4}$').hasMatch(text)) return false;
  final year = int.parse(text);
  return year >= 1900 && year <= 2100;
}

/// From 5 to 40 percent with at most one decimal, compared in tenths: a whole-number parse of
/// digits, never a `double`.
bool isYearlyRate(String typed) {
  final text = typed.trim();
  if (!RegExp(r'^\d{1,2}(\.\d)?$').hasMatch(text)) return false;
  final parts = text.split('.');
  final tenths = int.parse(parts[0]) * 10 + (parts.length > 1 ? int.parse(parts[1]) : 0);
  return tenths >= 50 && tenths <= 400;
}

/// What the details sheet holds: every field the text a person typed.
final class VehicleForm {
  const VehicleForm({
    this.vin = '',
    this.forgetVin = false,
    this.modelYear = '',
    this.make = '',
    this.model = '',
    this.trim = '',
    this.purchasePrice = '',
    this.purchaseDate = '',
    this.condition = Condition.unknown,
    this.estimate = false,
    this.yearlyRate = defaultRate,
    this.startFrom = 'PURCHASE',
  });

  /// The form as the car stands. The VIN field starts empty: empty keeps the saved one.
  factory VehicleForm.from(Asset asset) {
    final v = asset.vehicle;
    final said = v?.boughtNew;
    return VehicleForm(
      modelYear: v?.modelYear == null ? '' : '${v!.modelYear}',
      make: v?.make ?? '',
      model: v?.model ?? '',
      trim: v?.trim ?? '',
      purchasePrice: v?.purchasePrice == null ? '' : trimAmount(v!.purchasePrice!),
      purchaseDate: v?.purchaseDate ?? '',
      condition: said == null
          ? Condition.unknown
          : said
          ? Condition.bought
          : Condition.used,
      estimate: asset.estimate == 'DEPRECIATION',
      yearlyRate: v?.estimateRate == null ? defaultRate : trimDecimal(v!.estimateRate!),
      startFrom: v?.estimateFrom ?? _defaultStart(asset),
    );
  }

  final String vin;
  final bool forgetVin;
  final String modelYear;
  final String make;
  final String model;
  final String trim;
  final String purchasePrice;
  final String purchaseDate;
  final Condition condition;
  final bool estimate;
  final String yearlyRate;
  final String startFrom;

  VehicleForm copyWith({
    String? vin,
    bool? forgetVin,
    String? modelYear,
    String? make,
    String? model,
    String? trim,
    String? purchasePrice,
    String? purchaseDate,
    Condition? condition,
    bool? estimate,
    String? yearlyRate,
    String? startFrom,
  }) => VehicleForm(
    vin: vin ?? this.vin,
    forgetVin: forgetVin ?? this.forgetVin,
    modelYear: modelYear ?? this.modelYear,
    make: make ?? this.make,
    model: model ?? this.model,
    trim: trim ?? this.trim,
    purchasePrice: purchasePrice ?? this.purchasePrice,
    purchaseDate: purchaseDate ?? this.purchaseDate,
    condition: condition ?? this.condition,
    estimate: estimate ?? this.estimate,
    yearlyRate: yearlyRate ?? this.yearlyRate,
    startFrom: startFrom ?? this.startFrom,
  );

  /// A lookup fills only what it knew; what the member typed stays where it knew nothing.
  VehicleForm withDecoded(VinDecoded decoded) => copyWith(
    modelYear: decoded.modelYear == null ? null : '${decoded.modelYear}',
    make: decoded.make,
    model: decoded.model,
    trim: decoded.trim,
  );
}

/// A typed value later than the purchase is the better start (#151); otherwise the purchase.
String _defaultStart(Asset asset) {
  final bought = asset.vehicle?.purchaseDate;
  final asOf = asset.valueAsOf;
  final typedLater =
      asset.valueSource == 'MANUAL' && asOf != null && bought != null && asOf.compareTo(bought) > 0;
  return typedLater ? 'VALUE' : 'PURCHASE';
}

String? _textOrNull(String text) => text.trim().isEmpty ? null : text.trim();

/// `PUT /api/assets/{id}/vehicle`, the web's `buildVehicleRequest`: the details replace what is
/// stored; the VIN and the estimate say only a change.
Map<String, Object?> vehicleBody(Asset asset, VehicleForm form) => {
  'modelYear': form.modelYear.trim().isEmpty ? null : int.parse(form.modelYear.trim()),
  'make': _textOrNull(form.make),
  'model': _textOrNull(form.model),
  'trim': _textOrNull(form.trim),
  'purchasePrice': _textOrNull(form.purchasePrice),
  'purchaseDate': _textOrNull(form.purchaseDate),
  'boughtNew': switch (form.condition) {
    Condition.bought => true,
    Condition.used => false,
    Condition.unknown => null,
  },
  if (form.forgetVin)
    'vin': null
  else if (form.vin.trim().isNotEmpty)
    'vin': normalizeVin(form.vin),
  if (form.yearlyRate.trim().isNotEmpty) 'yearlyRate': form.yearlyRate.trim(),
  if (form.estimate) ...{
    'estimate': 'DEPRECIATION',
    'startFrom': form.startFrom,
  } else if (asset.estimate == 'DEPRECIATION')
    'estimate': null,
  'version': asset.version,
};

/// `GET /api/vin-lookup`: whether Look up is offered, and where a VIN would go.
final class VinLookupStatus {
  const VinLookupStatus({required this.enabled, required this.source});

  factory VinLookupStatus.fromJson(JsonMap json) =>
      VinLookupStatus(enabled: json.boolean('enabled'), source: json.string('source'));

  final bool enabled;
  final String source;
}

/// What the decoder said; any part may be missing. Nothing is saved by a lookup.
final class VinDecoded {
  const VinDecoded({this.modelYear, this.make, this.model, this.trim});

  factory VinDecoded.fromJson(JsonMap json) => VinDecoded(
    modelYear: json['modelYear'] == null ? null : json.integer('modelYear'),
    make: json.stringOrNull('make'),
    model: json.stringOrNull('model'),
    trim: json.stringOrNull('trim'),
  );

  final int? modelYear;
  final String? make;
  final String? model;
  final String? trim;
}
