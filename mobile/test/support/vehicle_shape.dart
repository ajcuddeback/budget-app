import 'asset_values_shape.dart';
import 'fixture_server.dart';

/// The vehicle routes (#151) **written by hand** and served through [FixtureServer.intercept], on
/// top of [ValuesFake]: *shape* fixtures, not claims about the backend's curve. The recording's
/// car gets details, and its estimate is on until a save turns it off. Look up answers from here:
/// nothing in a test reaches NHTSA.
final class VehicleFake {
  VehicleFake({this.lookupOn = false, this.estimated = true, this.showsFrom, ValuesFake? values})
    : values = values ?? ValuesFake();

  final ValuesFake values;
  bool lookupOn;
  bool estimated;

  /// The day the server says the estimate takes over from a typed value, if any.
  final String? showsFrom;

  /// Every write body this fake received: `{'vin': …}` for a lookup, the details for a save.
  final List<Object?> sent = [];

  /// How many lookups reached the server.
  int lookups = 0;

  static const details = <String, Object?>{
    'modelYear': 2021,
    'make': 'Subaru',
    'model': 'Outback',
    'trim': 'Premium',
    'vinEnding': '123456',
    'purchasePrice': '32000.0000',
    'purchaseDate': '2023-03-15',
    'boughtNew': false,
    'newCarFirstYear': false,
    'estimateRate': '15.0',
    'estimateFrom': 'PURCHASE',
    'estimateStartValue': '32000.0000',
    'estimateStartDate': '2023-03-15',
  };

  HistoryAnswer? answer(String method, Uri uri, Object? body) {
    if (uri.path == '/api/vin-lookup' && method == 'GET') {
      return (status: 200, body: {'enabled': lookupOn, 'source': 'vpic.nhtsa.dot.gov'});
    }
    if (uri.path == '/api/vin-lookup' && method == 'POST') {
      lookups++;
      sent.add(body);
      return (
        status: 200,
        body: {'modelYear': 2019, 'make': 'SUBARU', 'model': 'Outback', 'trim': null},
      );
    }
    if (uri.path == '/api/assets/ast-0001/vehicle' && method == 'PUT') {
      sent.add(body);
      estimated = (body! as Map<String, Object?>)['estimate'] == 'DEPRECIATION';
      return (status: 200, body: <String, Object?>{});
    }
    return values.answer(method, uri, body);
  }

  Object? _withVehicle(Object? body) {
    if (body is! Map<String, Object?>) return body;
    return {
      ...body,
      'content': [
        for (final a in (body['content']! as List<Object?>).cast<Map<String, Object?>>())
          if (a['kind'] == 'VEHICLE')
            {
              ...a,
              'estimate': estimated ? 'DEPRECIATION' : null,
              'vehicle': {...details, 'estimateShowsFrom': showsFrom},
            }
          else
            a,
      ],
    };
  }

  void installOn(FixtureServer server) {
    values.installOn(server);
    final listed = server.transform!;
    server
      ..intercept = answer
      ..transform = (path, body) =>
          path == '/api/assets' ? _withVehicle(listed(path, body) ?? body) : listed(path, body);
  }
}
