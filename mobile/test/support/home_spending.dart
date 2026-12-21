import 'fixture_server.dart';

/// Rewrites Home's Spending by category read (`GET /api/reports/spending-by-category?from=M&to=M`,
/// #142) for [month]. The body is the one `DemoFixtureIT` recorded for the same request in
/// `insights.generated.json`, which `FixtureServer` also serves by itself to a household whose own
/// recording has none.
///
/// [change] rewrites that recorded body for a state the demo does not reach (seven categories, a
/// second currency): a test of Home's selection, never a substitute for the recording.
void serveHomeSpending(
  FixtureServer server, {
  String month = '2026-08',
  Map<String, Object?> Function(Map<String, Object?> recorded)? change,
}) {
  final before = server.intercept;
  server.intercept = (method, uri, body) {
    if (method == 'GET' &&
        uri.path == '/api/reports/spending-by-category' &&
        uri.queryParameters['from'] == month &&
        uri.queryParameters['to'] == month) {
      final recorded = Map<String, Object?>.from(
        fixtureBody(
              'insights',
              state: 'demo',
              path: '/api/reports/spending-by-category?from=2026-08&to=2026-08',
            )!
            as Map<String, Object?>,
      );
      return (status: 200, body: change == null ? recorded : change(recorded));
    }
    return before?.call(method, uri, body);
  };
}

Map<String, Object?> _group(Map<String, Object?> report) =>
    (report['currencies']! as List<Object?>).first! as Map<String, Object?>;

/// The recorded month with no spending at all.
Map<String, Object?> noSpending(Map<String, Object?> report) {
  _group(report)
    ..['spending'] = '0.0000'
    ..['comparedSpending'] = '0.0000'
    ..['categories'] = <Object?>[]
    ..['uncategorised'] = {'spending': '0.0000', 'count': 0};
  return report;
}

/// Eight top-level categories, largest first, a smallest one that is a sliver, and a second
/// currency: the card's limit, its "All categories" link and its other-currency note.
Map<String, Object?> manySpending(Map<String, Object?> report) {
  final g = _group(report);
  const names = [
    'Bills',
    'Groceries',
    'Transport',
    'Eating Out',
    'Health',
    'Gifts',
    'Hobbies',
    'Subscriptions',
  ];
  const amounts = [
    '1578.3000',
    '791.1500',
    '362.0000',
    '241.2000',
    '120.0000',
    '60.0000',
    '30.0000',
    '0.5000',
  ];
  g['categories'] = [
    for (var i = 0; i < names.length; i++)
      {
        'categoryId': 'cat-$i',
        'name': names[i],
        'archived': false,
        'spending': amounts[i],
        'comparedSpending': '0.0000',
        'change': null,
        'share': '0.1000',
        'direct': amounts[i],
        'children': <Object?>[],
      },
  ];
  (report['currencies']! as List<Object?>).add({...g, 'currency': 'EUR', 'spending': '5.0000'});
  return report;
}
