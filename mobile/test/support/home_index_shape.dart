import 'package:budget_owl/core/json/json.dart';

import 'fixture_server.dart';

/// A home following the house price index (#150), for screens the demo household does not reach:
/// it has no home. The recorded car is copied into the Maple Street house, so the shape is the
/// recording's own, and the index's areas are answered by hand. Nothing here is the server's
/// arithmetic: the estimate is the rule worked once ($372,000 × 431.17 ÷ 418.95).
Object? Function(String path, Object? body) withHome({required bool following}) {
  return (path, body) {
    if (path != '/api/assets' || body is! JsonMap) return null;
    final content = body['content'];
    if (content is! List<Object?>) return null;
    final car = content.whereType<JsonMap>().firstWhere((a) => a['kind'] == 'VEHICLE');
    final home = <String, Object?>{
      ...car,
      'id': 'ast-0005',
      'name': 'Maple Street house',
      'kind': 'PROPERTY',
      'debtId': null,
      'debtName': null,
      'debtBalance': null,
      'debtCurrency': null,
      'equity': null,
      'equityReason': 'no-debt',
      if (following) ...{
        'value': '382850.5500',
        'valueAsOf': '2026-09-30',
        'valueSource': 'INDEX',
        'estimate': 'HOUSE_PRICE_INDEX',
        'homeIndex': {
          'area': 'STATE',
          'placeId': 'OH',
          'placeName': 'Ohio',
          'series': 'PURCHASE_ONLY',
          'period': '2026-Q3',
          'heldBack': false,
        },
      } else ...{
        'value': '372000.0000',
        'valueAsOf': '2025-06-01',
        'valueSource': 'MANUAL',
        'estimate': null,
        'homeIndex': null,
      },
    };
    return {
      ...body,
      'content': [...content, home],
    };
  };
}

/// `GET /api/house-price-index` with the index on and downloaded: a few areas.
HistoryAnswer? houseIndex(String method, Uri uri, Object? body) {
  if (method != 'GET' || uri.path != '/api/house-price-index') return null;
  return (
    status: 200,
    body: const {
      'enabled': true,
      'source': 'www.fhfa.gov',
      'loadedAt': '2026-12-01T03:12:00Z',
      'latest': '2026-Q3',
      'states': [
        {'placeId': 'IN', 'name': 'Indiana'},
        {'placeId': 'OH', 'name': 'Ohio'},
        {'placeId': 'PA', 'name': 'Pennsylvania'},
      ],
      'metros': [
        {'placeId': '17460', 'name': 'Cleveland-Elyria, OH'},
        {'placeId': '18140', 'name': 'Columbus, OH'},
      ],
    },
  );
}
