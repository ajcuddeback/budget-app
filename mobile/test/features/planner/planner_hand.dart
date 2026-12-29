import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../plans_harness.dart';

/// The answers `planner.generated.json` does not carry, written by hand (the exception the fixture
/// server makes for the terms and planned-extras routes). What is recorded is used as recorded:
/// the list, a scenario, the comparison, the real items, every apply, rename, duplicate, delete and
/// the replacement and removal of a change. What is here is a write whose body the recording never
/// sent (a removal of Rent, the debt plan's extra, an envelope) and the refusals the backend only
/// gives for a state a test reaches (`422` on apply, `404` on the real item, `429`).
///
/// A route is `METHOD /path`; [bodies] keeps what was sent to each.
final class Hand {
  final Map<String, HistoryAnswer Function(Object? body, Uri uri)> _routes = {};
  final Map<String, List<Object?>> bodies = {};

  void on(String route, HistoryAnswer Function(Object? body, Uri uri) answer) {
    _routes[route] = answer;
  }

  void answer(String route, int status, [Object? body]) =>
      on(route, (_, _) => (status: status, body: body));

  /// Every body sent to [route], in order.
  List<Object?> sent(String route) => bodies[route] ?? const [];

  HistoryAnswer? call(String method, Uri uri, Object? body) {
    final key = '$method ${uri.path}';
    final route = _routes[key];
    if (route == null) return null;
    bodies.putIfAbsent(key, () => []).add(body);
    return route(body, uri);
  }

  /// Answers first; a route it does not have goes on to what was attached before (the members).
  void attach(FixtureServer server) {
    final before = server.intercept;
    server.intercept = (method, uri, body) =>
        call(method, uri, body) ?? before?.call(method, uri, body);
  }
}

/// A problem response as the API sends one.
Map<String, Object?> problem(int status, String code, [Map<String, Object?> params = const {}]) => {
  'type': 'https://budgetowl.app/errors/$code',
  'title': code,
  'status': status,
  'code': code,
  'correlationId': 'fixture-correlation',
  if (params.isNotEmpty) 'params': params,
};

/// A change the server answers a write with.
Map<String, Object?> changeBody(
  String id,
  String kind,
  String type,
  String? targetId,
  String name,
  Map<String, Object?> payload, {
  String status = 'APPLIES',
}) => {
  'id': id,
  'seq': 9,
  'kind': kind,
  'targetType': type,
  'targetId': targetId,
  'targetName': name,
  'status': status,
  'payload': payload,
  'createdAt': '2026-08-20T12:00:00Z',
};

/// The household's members, which the recording predates (Redesign (A)): the list names who made
/// each scenario. Ada is the recorded owner; every recorded scenario is hers.
const List<Map<String, Object?>> plannerMembers = [
  {
    'id': 'mem-ada',
    'userId': 'user-ada',
    'email': 'ada@example.com',
    'displayName': 'Ada',
    'role': 'OWNER',
    'joinedAt': '2026-01-01T00:00:00Z',
  },
];

/// Answers the members read with [members], or [status] when it is not 200.
void answerMembers(
  FixtureServer server, {
  List<Map<String, Object?>> members = plannerMembers,
  int status = 200,
}) {
  final before = server.intercept;
  server.intercept = (method, uri, body) {
    if (method == 'GET' && uri.path == '/api/households/current/members') {
      return status == 200
          ? (
              status: 200,
              body: {
                'content': members,
                'page': 0,
                'size': 200,
                'totalElements': members.length,
                'totalPages': 1,
              },
            )
          : (status: status, body: problem(status, 'request-rejected'));
    }
    return before?.call(method, uri, body);
  };
}

/// Answers `GET /api/income/{id}` with the body the backend recorded for it.
///
/// The fixture server reserves that path for a hand-written route (the check-in's, #87) and answers
/// 404 unless one is set, even where a recording exists. The planner reads the real source to start
/// an edit and to confirm an apply, so it hands the recorded body back; [version] lets a test move
/// the source's version between two reads (a stale apply).
void useRecordedIncome(FixtureServer server, {int Function()? version}) {
  final decoded = jsonDecode(
    File('test/fixtures/planner.generated.json').readAsStringSync(),
  ) as Map<String, Object?>;
  final exchange = (decoded['exchanges']! as List<Object?>).cast<Map<String, Object?>>().firstWhere(
    (e) => e['method'] == 'GET' && (e['path']! as String).startsWith('/api/income/'),
  );
  server.incomeSource = (id) {
    final body = exchange['body']! as Map<String, Object?>;
    return (status: 200, body: version == null ? body : {...body, 'version': version()});
  };
}

/// Opens More, then Planner.
Future<Plans> openPlanner(
  WidgetTester tester, {
  String state = 'bill-and-extra-added',
  String who = 'owner',
  void Function(FixtureServer server)? prepare,
}) => Plans.open(
  tester,
  file: 'planner',
  state: state,
  who: who,
  prepare: (s) {
    useRecordedIncome(s);
    answerMembers(s);
    prepare?.call(s);
  },
  on: (p) async {
    await p.tap('More');
    await p.tap('What if…');
  },
);

/// Opens More, Planner, then the scenario called Raise in October (and, with [month], *Every figure
/// for {month}*: the month's full figures and every item).
Future<Plans> openScenario(
  WidgetTester tester, {
  String state = 'bill-and-extra-added',
  String who = 'owner',
  bool month = false,
  void Function(FixtureServer server)? prepare,
}) async {
  final p = await openPlanner(tester, state: state, who: who, prepare: prepare);
  await p.tap('Raise in October');
  if (month) await openAll(tester);
  return p;
}

/// Opens *Every figure for {month}*: the month's full figures and every item, with their controls.
Future<void> openAll(WidgetTester tester) async {
  final all = find.textContaining('Every figure for ');
  await tester.scrollUntilVisible(
    all,
    200,
    scrollable: find
        .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
        .last,
  );
  await tapVisible(tester, all.last);
}

/// A button by its accessible name, which says what it acts on: *Edit Salary*.
Finder named(String label) => find.byWidgetPredicate(
  (w) => w is Semantics && w.properties.label == label,
  description: 'something named $label',
);

/// Whether the button whose accessible name is [label] is enabled.
bool isEnabled(WidgetTester tester, String label) {
  final button = find.ancestor(
    of: named(label),
    matching: find.byWidgetPredicate((w) => w is ButtonStyleButton),
  );
  return (tester.widget(button.first) as ButtonStyleButton).onPressed != null;
}

/// A server that says Raise in October's first change removes the bill *Car payment*, which pays
/// the *Car loan* (#135): the scenario read, the comparison's changes and its Car payment line carry
/// `debtRemoved`, as the API now sends. [hand] answers the real bill the apply confirmation reads.
void removeCarPayment(FixtureServer server, Hand hand) {
  const debt = {'debtId': 'debt-car', 'debtName': 'Car loan'};
  Map<String, Object?> removal(Map<String, Object?> first) => {
    ...first,
    'kind': 'REMOVE',
    'targetType': 'BILL',
    'targetId': 'bill-car',
    'targetName': 'Car payment',
    'payload': <String, Object?>{},
    'debtRemoved': debt,
  };
  server.transform = (path, body) {
    if (body is! Map<String, Object?>) return null;
    List<Map<String, Object?>> swap(Object? raw) {
      final all = (raw! as List<Object?>).cast<Map<String, Object?>>();
      return [removal(all.first), ...all.skip(1)];
    }

    if (path.endsWith('/comparison')) {
      return {
        ...body,
        'changes': swap(body['changes']),
        'bills': [
          {
            'id': 'bill-car',
            'name': 'Car payment',
            'real': '342.0000',
            'scenario': null,
            'mark': 'REMOVED',
            'debtRemoved': debt,
          },
          ...(body['bills']! as List<Object?>),
        ],
      };
    }
    if (path.startsWith('/api/scenarios/') && body.containsKey('changes')) {
      return {...body, 'changes': swap(body['changes'])};
    }
    return null;
  };
  hand
    ..answer('GET /api/bills/bill-car', 200, {
      'id': 'bill-car',
      'name': 'Car payment',
      'expectedAmount': '342.0000',
      'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 15},
      'startDate': null,
      'version': 3,
    })
    ..attach(server);
}
