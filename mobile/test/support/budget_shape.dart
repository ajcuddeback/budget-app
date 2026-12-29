import 'dart:convert';
import 'dart:io';

import 'fixture_server.dart';

/// Budget's *This month* reads the summary and the bills for the month on screen. The recordings
/// have them for August, the month every screen of theirs opens on; for another month a test moves
/// to, the read answers 404 as a failed read does, and that card says *Couldn't load this* — which
/// is what the phone shows a person when the read fails. Nothing is invented: a recorded read is
/// still served from the recording. Chains onto any [FixtureServer.intercept] already set.
void answerUnrecordedMonths(FixtureServer server) {
  final earlier = server.intercept;
  final recorded = _recordedReads(server.name);
  server.intercept = (method, uri, body) {
    final taken = earlier?.call(method, uri, body);
    if (taken != null || method != 'GET') return taken;
    final monthRead =
        RegExp(r'^/api/periods/\d{4}-\d{2}/summary$').hasMatch(uri.path) ||
        uri.path == '/api/bills';
    if (!monthRead) return null;
    final key = _key(uri);
    final there = recorded[server.state]?.contains(key) ?? false;
    return there ? null : (status: 404, body: {'code': 'not-found'});
  };
}

/// An envelope as the server answers a PATCH: [recorded] (a body from the recording) with
/// [changes] laid over it.
Map<String, Object?> envelopeAnswer(Map<String, Object?> recorded, Map<String, Object?> changes) =>
    {...recorded, ...changes};

/// One envelope of a recorded month's list, by name.
Map<String, Object?> recordedEnvelope(String file, String state, String period, String name) {
  final page =
      fixtureBody(
            file,
            state: state,
            path: '/api/envelopes?period=$period&includeArchived=true&page=0&size=200',
          )!
          as Map<String, Object?>;
  return (page['content']! as List<Object?>).cast<Map<String, Object?>>().firstWhere(
    (e) => e['name'] == name,
  );
}

/// The shape ApiExceptionHandler gives a refused write.
Map<String, Object?> problem(int status, String code) => {
  'type': 'https://budgetowl.app/errors/$code',
  'title': 'Refused',
  'status': status,
  'code': code,
};

String _key(Uri uri) {
  final query = uri.queryParameters.entries.toList()..sort((a, b) => a.key.compareTo(b.key));
  return '${uri.path}?${query.map((e) => '${e.key}=${e.value}').join('&')}';
}

Map<String, Set<String>> _recordedReads(String name) {
  final decoded = jsonDecode(
    File('test/fixtures/$name.generated.json').readAsStringSync(),
  ) as Map<String, Object?>;
  final reads = <String, Set<String>>{};
  for (final e in decoded['exchanges']! as List<Object?>) {
    final exchange = e! as Map<String, Object?>;
    if (exchange['method'] != 'GET') continue;
    reads
        .putIfAbsent(exchange['state']! as String, () => {})
        .add(_key(Uri.parse('http://x${exchange['path']}')));
  }
  return reads;
}
