import 'package:budget_owl/core/json/json.dart';

/// A household holding every metal, several holdings of some (#100): the recorded asset list plus
/// extra holdings copied from its one recorded gold holding. Used as `FixtureServer.transform`.
///
/// Gold 3, silver 14, platinum 1, palladium 2 — a long list, which is what the folds are for. A
/// state the demo does not reach, so the shape is the recording's own with new ids, names and
/// values.
Object? Function(String path, Object? body) manyMetals() {
  return (path, body) {
    if (path != '/api/assets' || body is! JsonMap) return null;
    final content = body['content'];
    if (content is! List<Object?>) return null;
    final gold = content.whereType<JsonMap>().firstWhere((a) => a['metal'] == 'GOLD');
    final extra = <Object?>[];
    var n = 100;
    void add(String metal, String name, String value) {
      n += 1;
      extra.add({
        ...gold,
        'id': 'ast-$n',
        'name': name,
        'metal': metal,
        'value': value,
        'quantity': '10.000000',
      });
    }

    add('GOLD', 'Gold bars', '1200.0000');
    add('GOLD', 'Gold coins', '800.5000');
    for (var i = 1; i <= 14; i++) {
      add('SILVER', 'Silver round $i', '${40 + i}.2500');
    }
    add('PLATINUM', 'Platinum bar', '2100.0000');
    add('PALLADIUM', 'Palladium coin', '900.0000');
    add('PALLADIUM', 'Palladium bar', '1100.0000');
    return {
      ...body,
      'content': [...content, ...extra],
    };
  };
}
