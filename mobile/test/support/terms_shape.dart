import 'fixture_server.dart';

/// `GET /api/bills/{id}/terms` and `GET /api/debts/{id}/terms` as the server sends them (#61,
/// ADR-0056), **written by hand** — the recordings predate them. A bare JSON array, oldest first;
/// the first row has no date. Amounts are strings at the server's four decimals.

Map<String, Object?> billTermsRow(
  String id,
  String? from,
  String amount, {
  bool varies = false,
  String? tolerance,
  String currency = 'USD',
}) => {
  'id': id,
  'effectiveFrom': from,
  'expectedAmount': amount,
  'currency': currency,
  'amountVaries': varies,
  'tolerance': tolerance,
};

Map<String, Object?> debtTermsRow(
  String id,
  String? month, {
  String? apr = '6.5000',
  String minimum = '342.0000',
  String? payment,
  int? monthsLeft,
  String? payoffMonth,
  int? originalTermMonths,
  String? escrow,
  String? insurance,
  String? fees,
  String? extra,
  String currency = 'USD',
}) => {
  'id': id,
  'effectiveMonth': month,
  'apr': apr,
  'minimumPayment': minimum,
  'payment': payment,
  'monthsLeft': monthsLeft,
  'payoffMonth': payoffMonth,
  'originalTermMonths': originalTermMonths,
  'escrowPerPayment': escrow,
  'insurancePerPayment': insurance,
  'feesPerPayment': fees,
  'extraPerMonth': extra,
  'currency': currency,
};

/// Three rows of the amount history: the start, a rise from a date, then a fixed amount that
/// begins to vary.
List<Map<String, Object?>> demoBillTerms() => [
  billTermsRow('bt-1', null, '120.0000'),
  billTermsRow('bt-2', '2026-03-01', '135.0000'),
  billTermsRow('bt-3', '2027-01-15', '135.0000', varies: true, tolerance: '10.0000'),
];

/// A mortgage whose escrow rose and whose rate was refinanced.
List<Map<String, Object?>> demoDebtTerms() => [
  debtTermsRow('dt-1', null, minimum: '1450.0000', escrow: '550.0000', originalTermMonths: 360),
  debtTermsRow(
    'dt-2',
    '2026-01',
    minimum: '1450.0000',
    escrow: '600.0000',
    originalTermMonths: 360,
  ),
  debtTermsRow(
    'dt-3',
    '2027-01',
    apr: '5.2500',
    minimum: '1380.0000',
    escrow: '650.0000',
    originalTermMonths: 300,
    extra: '100.0000',
  ),
];

HistoryAnswer termsList(List<Map<String, Object?>> rows) => (status: 200, body: rows);
