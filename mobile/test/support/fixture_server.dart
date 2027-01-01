import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

/// The phone's fake server: it answers **only** the exchanges `DemoFixtureIT` recorded against the
/// real application, and fails the test on anything else.
///
/// The mobile twin of the web harness's mock, which answers an unknown route with a loud `501`.
/// Here the same `501` comes back *and* the request is recorded as a miss, and every test that
/// builds a server checks there were none when it ends — a screen that asked for something nobody
/// generated cannot pass by rendering an error state nobody looked at.
///
/// An exchange matches on state, method, path and query (in any order), the bearer's owner, any
/// required header, and the JSON body exactly. A matched write moves the server to the state its
/// recording left the real one in, so a test sees the ledger the API would have shown it.
final class FixtureServer implements HttpClientAdapter {
  FixtureServer._(this._exchanges, this.state, this.origin, this.name);

  /// Loads `test/fixtures/<name>.generated.json`, starting in [state], serving [origin].
  factory FixtureServer.load(
    String name, {
    required String state,
    String origin = testServerOrigin,
  }) {
    final file = File('test/fixtures/$name.generated.json');
    final decoded = jsonDecode(file.readAsStringSync()) as Map<String, Object?>;
    final exchanges = [
      for (final e in decoded['exchanges']! as List<Object?>)
        _Exchange.fromJson(e! as Map<String, Object?>),
    ];
    _refuseAmbiguity(name, exchanges);
    final server = FixtureServer._(exchanges, state, Uri.parse(origin), name);
    addTearDown(server.verifyNoMisses);
    return server;
  }

  /// Two recordings of the same request in the same state with different answers would make the
  /// fake answer whichever comes first — a test passing or failing on file order. Refused.
  static void _refuseAmbiguity(String name, List<_Exchange> exchanges) {
    final answers = <String, String>{};
    for (final e in exchanges) {
      final query = e.uri.queryParameters.entries.toList()..sort((a, b) => a.key.compareTo(b.key));
      final headers = e.requestHeaders.entries.toList()..sort((a, b) => a.key.compareTo(b.key));
      final key = jsonEncode([
        e.state,
        e.method,
        e.uri.path,
        [for (final q in query) '${q.key}=${q.value}'],
        e.auth,
        [for (final h in headers) '${h.key}=${h.value}'],
        e.request,
      ]);
      final answer = jsonEncode([e.status, e.body, e.then, e.responseHeaders]);
      final earlier = answers.putIfAbsent(key, () => answer);
      if (earlier != answer) {
        throw StateError('$name.generated.json answers $key two different ways');
      }
    }
  }

  final List<_Exchange> _exchanges;
  final Uri origin;

  /// The fixture file this server was loaded from.
  final String name;

  /// The state the next request is answered in.
  String state;

  /// Requests that matched nothing. Checked at tear-down.
  final List<String> misses = [];

  /// Every request answered, in order: `METHOD /path?query`.
  final List<String> served = [];

  /// The `Authorization` header of every request, or null where there was none.
  final List<String?> authorizations = [];

  /// Whether anything closed this transport. The app shares one adapter, so closing it breaks every
  /// later request — as `IOHttpClientAdapter` does. A request after it is a miss and an error.
  bool closed = false;

  /// While set, every request fails as a phone with no network does.
  bool offline = false;

  /// While set, every request fails as a server that does not answer does.
  bool noAnswer = false;

  /// Holds a request until the future it returns completes: for a screen that must not wait on a
  /// slow answer. Null, or a null future, answers at once.
  Future<void>? Function(String method, Uri uri)? hold;

  /// `GET /api/net-worth/history`, **written by hand**: DemoFixtureIT has not been taught this
  /// endpoint yet (the web's UI harness keeps a shape fixture for the same reason), so unlike every
  /// other answer here it is not read back from the backend. See `net_worth_history_shape.dart`.
  ///
  /// Unset, the server answers 404 as a release-behind server does, and the request is not counted
  /// as a miss. A test of the history sets it, and every range asked is in [historyRanges].
  HistoryAnswer Function(String range)? history;

  /// The `range` of every history request answered, in order.
  final List<String> historyRanges = [];

  /// `GET /api/debt-plan/history`, `GET /api/debts/{id}/balances` and the two old-statement writes,
  /// **written by hand** for the same reason as [history] (#73): the backend's fixture generator
  /// has not been taught them. Unset, each answers 404 as a release-behind server does, and is not
  /// counted as a miss. Every one answered is in [served] (`METHOD /path?query`), and a write's
  /// body in [handBodies].
  HistoryAnswer Function(String range)? planHistory;
  HistoryAnswer Function(String debtId)? keptBalances;
  HistoryAnswer Function(String method, String debtId, String? anchorId, Object? body)?
  pastBalanceWrite;

  /// `GET /api/bills/{id}/terms`, `GET /api/debts/{id}/terms` and their two removals (#61,
  /// ADR-0056), **written by hand** for the same reason: the recordings predate them. Called with
  /// the method, the bill's or debt's id, the terms id of a removal (else null) and its body. Unset,
  /// each answers 404 as a release-behind server does, and is not counted as a miss.
  HistoryAnswer Function(String method, String id, String? termsId)? billTerms;
  HistoryAnswer Function(String method, String id, String? termsId)? debtTerms;

  /// `/api/debt-plan/planned-extras` (#68, ADR-0057), **written by hand** for the same reason: the
  /// recordings predate it. Called with the method, the row's id (null on the collection), the
  /// request's URI and its body. Unset, it answers 404 as a release-behind server does, which is
  /// how every other screen's test stays what it was, and is not counted as a miss.
  HistoryAnswer Function(String method, String? id, Uri uri, Object? body)? plannedExtras;

  /// `GET /api/accounts/{id}/import-card-rules` and `DELETE .../{ruleId}` (#65, file-import.md rule
  /// 13), **written by hand** for the same reason: the recordings predate them. Called with the
  /// method, the account's id, the rule's id (null on the list) and the request's body. Unset, it
  /// answers 404 as a release-behind server does, which is how every other card test stays what it
  /// was, and is not counted as a miss.
  HistoryAnswer Function(String method, String accountId, String? ruleId, Object? body)? cardRules;

  /// `GET /api/income/{id}?period=` (#87), **written by hand**: the check-in recordings predate the
  /// phone reading a source to find its account. Called with the id. Unset, it answers 404 as a
  /// release-behind server does, which is not counted as a miss, and the sheet offers no deposit.
  HistoryAnswer Function(String id)? incomeSource;

  /// `GET /api/assets/metals/history?range=` (#80), **written by hand**: the recordings predate it.
  /// Called with the range. Unset, it answers 404 as a release-behind server does, which is how
  /// every other Assets test stays what it was, and is not counted as a miss. Every range asked is
  /// in [metalHistoryRanges].
  HistoryAnswer Function(String range)? metalHistory;
  final List<String> metalHistoryRanges = [];

  /// `GET|POST /api/assets/{id}/metal-entries` and `DELETE .../{entryId}` (#80), **written by hand**
  /// for the same reason. Called with the method, the asset's id, the entry's id (null on the
  /// collection) and the request's body. Unset, it answers 404 and is not counted as a miss.
  HistoryAnswer Function(String method, String assetId, String? entryId, Object? body)?
  metalEntries;

  /// `GET /api/periods/{period}/advice` and `POST /api/tips/dismissals` (#30, #31), **written by
  /// hand** for the same reason: the recordings predate them. Called with the method, the request's
  /// URI and its body. Unset, each answers 404 as a release-behind server does, which is how every
  /// other screen's test stays what it was, and is not counted as a miss.
  HistoryAnswer Function(String method, Uri uri, Object? body)? advice;

  /// A test's own answer to any one request, taken before the recordings: for a body the backend's
  /// generator has never recorded (a dated change, #61), so the test can still read what was sent.
  /// Returns null to leave the request to the recordings. An answer is counted in [served] and its
  /// body in [handBodies] like any hand-written route.
  HistoryAnswer? Function(String method, Uri uri, Object? body)? intercept;

  /// As [intercept], for an answer that is not a JSON document — a file the API sends as text, with
  /// its own response headers (a log export's `X-Log-Export-Truncated`). The body is served exactly
  /// as given. Asked before [intercept]; null leaves the request to it.
  ({int status, String body, Map<String, String> headers})? Function(String method, Uri uri)?
  interceptText;

  /// Rewrites a recorded answer before it is served — a debt flipped to read its card's ledger, say,
  /// where the recording has none. Returns null to leave the body as recorded. A test of a state
  /// the demo does not reach, never a substitute for a recording of one that it does.
  Object? Function(String path, Object? body)? transform;

  /// `/api/bank-connections`, `/api/bank-account-links`, `/api/bank-investment-links` and
  /// `/api/bank-matches` and `/api/bank-pairs`, **written by
  /// hand** (`bank_shape.dart`): the recordings predate them. Unset, each answers 404 as a server
  /// older than bank connections does, which is how every other test stays what it was, and is not
  /// counted as a miss.
  HistoryAnswer? Function(String method, Uri uri, Object? body)? bank;

  /// The JSON body of every hand-written write answered, in order.
  final List<Object?> handBodies = [];

  /// Goes offline as soon as an exchange whose `METHOD /path` starts with this has been served —
  /// for a screen that must meet a failure on its own first read.
  String? offlineAfter;

  void verifyNoMisses() {
    expect(
      misses,
      isEmpty,
      reason:
          'the app asked for exchanges no fixture records. Generate them with DemoFixtureIT '
          '(mvn -f backend test -Dtest=DemoFixtureIT -Dfixtures.write=true) rather than writing '
          'a response by hand.',
    );
  }

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    if (closed) {
      misses.add('${options.method} ${options.uri.path} — after the shared adapter was closed');
      throw StateError("Can't establish connection after the adapter was closed (as the real one)");
    }
    if (offline) {
      throw DioException.connectionError(
        requestOptions: options,
        reason: 'Failed host lookup',
        error: const SocketException('Failed host lookup: no network'),
      );
    }
    if (noAnswer) {
      throw DioException.connectionTimeout(
        requestOptions: options,
        timeout: const Duration(seconds: 10),
      );
    }

    final held = hold?.call(options.method, options.uri);
    if (held != null) await held;

    final bytes = <int>[];
    if (requestStream != null) await requestStream.forEach(bytes.addAll);
    final Object? body = bytes.isEmpty ? null : jsonDecode(utf8.decode(bytes));
    final uri = options.uri;
    final auth = options.headers['Authorization'] as String?;
    authorizations.add(auth);
    final described =
        '$state: ${options.method} ${uri.path}'
        '${uri.hasQuery ? '?${uri.query}' : ''}${body == null ? '' : ' ${jsonEncode(body)}'}';

    if (uri.origin != origin.origin) {
      misses.add('$described — sent to ${uri.origin}, not the test server');
      return _miss();
    }
    if (options.method == 'GET' && uri.path == '/api/net-worth/history') {
      return _history(uri, auth);
    }
    final text = auth == null ? null : interceptText?.call(options.method, uri);
    if (text != null) {
      served.add('${options.method} ${uri.path}${uri.hasQuery ? '?${uri.query}' : ''}');
      return ResponseBody.fromString(
        text.body,
        text.status,
        headers: {
          for (final h in text.headers.entries) h.key.toLowerCase(): [h.value],
        },
      );
    }
    final taken = auth == null ? null : intercept?.call(options.method, uri, body);
    if (taken != null) {
      served.add('${options.method} ${uri.path}${uri.hasQuery ? '?${uri.query}' : ''}');
      if (options.method != 'GET') handBodies.add(body);
      return ResponseBody.fromString(
        taken.body == null ? '' : jsonEncode(taken.body),
        taken.status,
        headers: {
          Headers.contentTypeHeader: [
            if (taken.status >= 400) 'application/problem+json' else 'application/json',
          ],
        },
      );
    }
    final hand = _handWritten(options.method, uri, body, auth);
    if (hand != null) return hand;
    // Every debt with the archived ones (`includeArchived=true`, ADR-0092) postdates the
    // recordings. Unrecorded, it is answered with the plan's own list from the same state: none of
    // the recorded households has archived a debt, so the two lists are the same list.
    final everyDebt =
        options.method == 'GET' &&
        uri.path == '/api/debts' &&
        uri.queryParameters['includeArchived'] == 'true';
    final match =
        _find(options, uri, body, auth) ??
        (everyDebt
            ? _find(
                options,
                uri.replace(queryParameters: {...uri.queryParameters, 'includeArchived': 'false'}),
                body,
                auth,
              )
            : null);
    // The weekly check-in reads the month lists to tag one-time lines (#104). Its recordings predate
    // that, so there they answer 404 and the tag is left out, as when the read fails. Home's Coming
    // up reads the month's paychecks (0.9.0), which most recordings predate too: there it shows the
    // bills alone, as when that read fails.
    final checkInLists =
        options.method == 'GET' &&
        ((name.startsWith('check-in') && uri.path == '/api/bills') || uri.path == '/api/income');
    // Needs you's "Needs a category" (0.9.0) reads the uncategorised rows, which most recordings
    // predate: there it answers 404 and the kind is left out, as when the read fails.
    final uncategorisedRead =
        options.method == 'GET' &&
        uri.path == '/api/transactions' &&
        uri.queryParameters['uncategorised'] == 'true';
    // The plan-link reads (#112, #115) are answered by a test's [intercept]. Unset, they answer 404 as a
    // server a release behind does: not a miss, and the phone hides the feature.
    final planLinkRead =
        options.method == 'GET' &&
        RegExp(
          r'^/api/(transactions/[^/]+/plan-candidates|plan-candidates|transactions/duplicates|bills/[^/]+/occurrences/[^/]+/transaction-candidates|income/[^/]+/paychecks/[^/]+/deposit-candidates)$',
        ).hasMatch(uri.path);
    // Cash back (#148) is recorded only in `cash-back`. Every other recording predates it, so there
    // its reads answer 404 as a server a release behind does: not a miss, and the section is left
    // out of the card page and Insights.
    final cashBackRead =
        options.method == 'GET' &&
        RegExp(r'^/api/(accounts/[^/]+/cash-back|reports/cash-back)$').hasMatch(uri.path);
    // The house price index (#150) is not recorded: the demo household has no home. Its read
    // answers 404 as a server a release behind does, and the sheet offers no index, unless a
    // test's [intercept] answers it.
    final houseIndexRead = options.method == 'GET' && uri.path == '/api/house-price-index';
    // Rules and "Looks like a bill" (#97, #98) postdate every recording: there their reads answer 404
    // as a server a release behind does, not a miss, and the phone leaves the section out. A test of
    // them answers through [intercept] (`rules_shape.dart`).
    // Statement names (#163) and the Rules screen's reads (#196) postdate them too, the same way.
    final rulesRead =
        options.method == 'GET' &&
        RegExp(
          '^/api/(rules|rules/overview|rules/summary|bill-suggestions|bill-matches|'
          r'bills/[^/]+/statement-names|needs-you/summary)$',
        ).hasMatch(uri.path);
    // Tags (#96) are answered by a test's [intercept] (`tags_shape.dart`): every recording predates
    // them. Unset, the list answers 404 as a server a release behind does: not a miss, and the phone
    // offers neither Split nor Tags.
    final tagsRead = options.method == 'GET' && uri.path == '/api/tags';
    // Redesign (A), phase 7: Admin's status tiles read System health on opening, and Preferences
    // summarises the devices list. Most recordings predate both reads (health is recorded in four
    // household states, devices only in the demo story); elsewhere they answer 404, not a miss,
    // and the tile says it couldn't check, the row shows no summary. A test may [intercept] them.
    final redesignRead =
        options.method == 'GET' &&
        (uri.path == '/api/admin/health' || uri.path == '/api/auth/devices');
    if (match == null &&
        (planLinkRead ||
            cashBackRead ||
            houseIndexRead ||
            rulesRead ||
            tagsRead ||
            uncategorisedRead ||
            redesignRead)) {
      // The shape ApiExceptionHandler gives a route that does not exist (NoResourceFoundException):
      // code request-rejected. A missing resource is code not-found, which is a different answer.
      return ResponseBody.fromString(
        jsonEncode({
          'type': 'https://budgetowl.app/errors/request-rejected',
          'title': 'Request rejected',
          'status': 404,
          'code': 'request-rejected',
        }),
        404,
        headers: {
          Headers.contentTypeHeader: ['application/problem+json'],
        },
      );
    }
    // Card usage (#64) is read beside the accounts list and a card's page, card reminders (#23)
    // whenever the phone syncs them. Only the cards (and, for usage, accounts) recordings have
    // them; elsewhere they answer 404 as a server a release behind does: not a miss, and the phone
    // does what it did before. The Accounts tab reads the debts beside its list (accounts.md,
    // *Redesign (A)*); a recording without them answers 404 the same way, and the tab leaves
    // *What you owe* out.
    if (match == null &&
        options.method == 'GET' &&
        (uri.path == '/api/card-usage' ||
            uri.path == '/api/card-reminders' ||
            uri.path == '/api/debts')) {
      return ResponseBody.fromString(
        '{"code":"not-found"}',
        404,
        headers: {
          Headers.contentTypeHeader: ['application/problem+json'],
        },
      );
    }
    if (match == null &&
        options.method == 'GET' &&
        (uri.path == '/api/release-notes' || checkInLists)) {
      // Only the household recording has the notes. Elsewhere the screens read them to decide
      // whether to offer One time (#104) and Sell (#103), and a server that has none answers 404 as one a release
      // behind does: not a miss, and neither is offered.
      if (!checkInLists) served.add('GET /api/release-notes');
      return ResponseBody.fromString(
        '{"code":"not-found"}',
        404,
        headers: {
          Headers.contentTypeHeader: ['application/problem+json'],
        },
      );
    }
    // Home's Spending by category card (#142) reads the report for the month in progress, which
    // only the insights and demo recordings have. Every other household lands on Home too, so for
    // August 2026 it is answered with the body DemoFixtureIT recorded in `insights` (nothing is
    // invented); any other month answers 404, as a server a release behind does.
    if (match == null &&
        options.method == 'GET' &&
        uri.path == '/api/reports/spending-by-category') {
      final recorded =
          uri.queryParameters['from'] == '2026-08' && uri.queryParameters['to'] == '2026-08';
      if (recorded) served.add('GET ${uri.path}?${uri.query}');
      return ResponseBody.fromString(
        recorded
            ? jsonEncode(
                fixtureBody(
                  'insights',
                  state: 'demo',
                  path: '/api/reports/spending-by-category?from=2026-08&to=2026-08',
                ),
              )
            : '{"code":"not-found"}',
        recorded ? 200 : 404,
        headers: {
          Headers.contentTypeHeader: [
            if (recorded) 'application/json' else 'application/problem+json',
          ],
        },
      );
    }
    // The card reminders' sync reads the member's notification settings for "Include names and
    // amounts" whenever it books one, and most recordings predate that. Unrecorded, it answers 404,
    // which the sync takes as off, and is not counted as a miss; a test sets it with [intercept].
    if (match == null && options.method == 'GET' && uri.path == '/api/notification-settings') {
      return ResponseBody.fromString(
        '{"code":"not-found"}',
        404,
        headers: {
          Headers.contentTypeHeader: ['application/problem+json'],
        },
      );
    }
    if (match == null) {
      misses.add(described);
      return _miss();
    }
    final line = '${options.method} ${uri.path}${uri.hasQuery ? '?${uri.query}' : ''}';
    served.add(line);
    if (offlineAfter != null && line.startsWith(offlineAfter!)) offline = true;
    if (match.then != null) state = match.then!;
    // A recorded string is a text representation (a report's CSV), served as the bytes the API
    // sent; anything else is a JSON document. No API route answers a bare JSON string.
    final answer = transform?.call(uri.path, match.body) ?? match.body;
    return ResponseBody.fromString(
      answer == null
          ? ''
          : answer is String
          ? answer
          : jsonEncode(answer),
      match.status,
      headers: {
        Headers.contentTypeHeader: [
          if (match.status >= 400) 'application/problem+json' else 'application/json',
        ],
        for (final h in match.responseHeaders.entries) h.key.toLowerCase(): [h.value],
      },
    );
  }

  _Exchange? _find(RequestOptions options, Uri uri, Object? body, String? auth) {
    bool matches(_Exchange e, {required bool exactState}) {
      if (exactState ? e.state != state : e.state != '*') return false;
      if (e.method != options.method) return false;
      if (e.uri.path != uri.path) return false;
      if (!_sameMap(e.uri.queryParameters, uri.queryParameters)) return false;
      final expectedAuth = e.auth == null ? null : 'Bearer fixture-token-${e.auth}';
      if (expectedAuth != auth) return false;
      for (final h in e.requestHeaders.entries) {
        if (options.headers[h.key] != h.value) return false;
      }
      return _deepEquals(e.request, _withoutNewerFlags(e.request, body));
    }

    for (final e in _exchanges) {
      if (matches(e, exactState: true)) return e;
    }
    for (final e in _exchanges) {
      if (matches(e, exactState: false)) return e;
    }
    return null;
  }

  /// The flags this phone sends that every recording predates (#115): `requireTransaction` and
  /// `requireDeposit`. A recorded request that lacks them matches a phone's body that carries them,
  /// so the old exchanges keep driving the screens; a body is compared with the flag in the
  /// request builders' tests and in the hand-answered ones, where it is asserted.
  static Object? _withoutNewerFlags(Object? recorded, Object? body) {
    if (recorded is! Map || body is! Map) return body;
    return {
      for (final e in body.entries)
        if (recorded.containsKey(e.key) ||
            (e.key != 'requireTransaction' && e.key != 'requireDeposit'))
          e.key: e.value,
    };
  }

  /// The hand-written debt history routes, or null when [uri] is not one of them.
  ResponseBody? _handWritten(String method, Uri uri, Object? body, String? auth) {
    final segments = uri.pathSegments;
    HistoryAnswer? Function() serve = () => null;
    final termsOf = switch (segments.length >= 4 && segments[0] == 'api' ? segments[1] : '') {
      'bills' => billTerms,
      'debts' => debtTerms,
      _ => null,
    };
    final isCardRules =
        (segments.length == 4 || segments.length == 5) &&
        segments[0] == 'api' &&
        segments[1] == 'accounts' &&
        segments[3] == 'import-card-rules';
    final isPlannedExtras =
        (segments.length == 3 || segments.length == 4) &&
        segments[0] == 'api' &&
        segments[1] == 'debt-plan' &&
        segments[2] == 'planned-extras';
    final isTerms =
        segments.length >= 4 &&
        segments[0] == 'api' &&
        (segments[1] == 'bills' || segments[1] == 'debts') &&
        segments[3] == 'terms';
    final isMetalHistory =
        method == 'GET' &&
        segments.length == 4 &&
        segments[0] == 'api' &&
        segments[1] == 'assets' &&
        segments[2] == 'metals' &&
        segments[3] == 'history';
    final isMetalEntries =
        (segments.length == 4 || segments.length == 5) &&
        segments[0] == 'api' &&
        segments[1] == 'assets' &&
        segments[3] == 'metal-entries';
    final isAdvice =
        (method == 'GET' &&
            segments.length == 4 &&
            segments[0] == 'api' &&
            segments[1] == 'periods' &&
            segments[3] == 'advice') ||
        (method == 'POST' && uri.path == '/api/tips/dismissals');
    if (segments.length >= 2 &&
        segments[0] == 'api' &&
        const {
          'bank-connections',
          'bank-account-links',
          'bank-investment-links',
          'bank-matches',
          'bank-pairs',
        }.contains(segments[1])) {
      final shape = bank;
      serve = () => shape?.call(method, uri, body);
    } else if (isAdvice) {
      final shape = advice;
      serve = () => shape?.call(method, uri, body);
    } else if (isMetalHistory) {
      final shape = metalHistory;
      final range = uri.queryParameters['range'] ?? '1m';
      serve = () {
        final answer = shape?.call(range);
        if (answer != null) metalHistoryRanges.add(range);
        return answer;
      };
    } else if (isMetalEntries) {
      final shape = metalEntries;
      serve = () =>
          shape?.call(method, segments[2], segments.length == 5 ? segments[4] : null, body);
    } else if (method == 'GET' &&
        segments.length == 3 &&
        segments[0] == 'api' &&
        segments[1] == 'income') {
      final shape = incomeSource;
      serve = () => shape?.call(segments[2]);
    } else if (isCardRules) {
      final shape = cardRules;
      serve = () =>
          shape?.call(method, segments[2], segments.length == 5 ? segments[4] : null, body);
    } else if (isPlannedExtras) {
      final shape = plannedExtras;
      serve = () => shape?.call(method, segments.length == 4 ? segments[3] : null, uri, body);
    } else if (isTerms &&
        ((segments.length == 4 && method == 'GET') ||
            (segments.length == 5 && method == 'DELETE'))) {
      serve = () => termsOf?.call(method, segments[2], segments.length == 5 ? segments[4] : null);
    } else if (method == 'GET' && uri.path == '/api/debt-plan/history') {
      final shape = planHistory;
      serve = () => shape?.call(uri.queryParameters['range'] ?? 'all');
    } else if (segments.length == 4 && (segments[0] == 'api' && segments[1] == 'debts')) {
      final id = segments[2];
      if (method == 'GET' && segments[3] == 'balances') {
        final shape = keptBalances;
        serve = () => shape?.call(id);
      } else if (method == 'POST' && segments[3] == 'past-balances') {
        final shape = pastBalanceWrite;
        serve = () => shape?.call(method, id, null, body);
      } else {
        return null;
      }
    } else if (segments.length == 5 &&
        method == 'DELETE' &&
        (segments[0] == 'api' && segments[1] == 'debts') &&
        segments[3] == 'past-balances') {
      final shape = pastBalanceWrite;
      serve = () => shape?.call(method, segments[2], segments[4], body);
    } else {
      return null;
    }
    final answer = (auth == null ? null : serve()) ?? (status: 404, body: {'code': 'not-found'});
    if (auth != null && answer.status != 404) {
      served.add('$method ${uri.path}${uri.hasQuery ? '?${uri.query}' : ''}');
      if (method != 'GET') handBodies.add(body);
    }
    return ResponseBody.fromString(
      answer.body == null ? '' : jsonEncode(answer.body),
      answer.status,
      headers: {
        Headers.contentTypeHeader: [
          if (answer.status >= 400) 'application/problem+json' else 'application/json',
        ],
      },
    );
  }

  ResponseBody _history(Uri uri, String? auth) {
    final shape = history;
    final range = uri.queryParameters['range'] ?? '1y';
    final HistoryAnswer answer;
    if (shape == null || auth == null) {
      answer = (status: 404, body: {'code': 'not-found'});
    } else {
      answer = shape(range);
      served.add('GET ${uri.path}?${uri.query}');
      historyRanges.add(range);
    }
    return ResponseBody.fromString(
      answer.body == null ? '' : jsonEncode(answer.body),
      answer.status,
      headers: {
        Headers.contentTypeHeader: [
          if (answer.status >= 400) 'application/problem+json' else 'application/json',
        ],
      },
    );
  }

  ResponseBody _miss() => ResponseBody.fromString(
    '{"code":"fixture-miss"}',
    501,
    headers: {
      Headers.contentTypeHeader: ['application/problem+json'],
    },
  );

  @override
  void close({bool force = false}) => closed = true;
}

/// What a hand-written route answers: a status and a JSON body.
typedef HistoryAnswer = ({int status, Object? body});

/// The origin every widget test's server is at. Not a real host, and never contacted.
const String testServerOrigin = 'https://owl.example.test';

final class _Exchange {
  _Exchange({
    required this.state,
    required this.method,
    required this.uri,
    required this.auth,
    required this.requestHeaders,
    required this.request,
    required this.status,
    required this.responseHeaders,
    required this.body,
    required this.then,
  });

  factory _Exchange.fromJson(Map<String, Object?> json) => _Exchange(
    state: json['state']! as String,
    method: json['method']! as String,
    uri: Uri.parse(json['path']! as String),
    auth: json['auth'] as String?,
    requestHeaders: {
      ...?(json['requestHeaders'] as Map<String, Object?>?)?.map(
        (k, v) => MapEntry(k, v! as String),
      ),
    },
    request: json['request'],
    status: json['status']! as int,
    responseHeaders: {
      ...?(json['responseHeaders'] as Map<String, Object?>?)?.map(
        (k, v) => MapEntry(k, v! as String),
      ),
    },
    body: json['body'],
    then: json['then'] as String?,
  );

  final String state;
  final String method;
  final Uri uri;
  final String? auth;
  final Map<String, String> requestHeaders;
  final Object? request;
  final int status;
  final Map<String, String> responseHeaders;
  final Object? body;
  final String? then;
}

bool _sameMap(Map<String, String> a, Map<String, String> b) =>
    a.length == b.length && a.entries.every((e) => b[e.key] == e.value);

bool _deepEquals(Object? a, Object? b) {
  if (a is Map && b is Map) {
    return a.length == b.length && a.keys.every((k) => b.containsKey(k) && _deepEquals(a[k], b[k]));
  }
  if (a is List && b is List) {
    if (a.length != b.length) return false;
    for (var i = 0; i < a.length; i++) {
      if (!_deepEquals(a[i], b[i])) return false;
    }
    return true;
  }
  return a == b;
}

/// The fixture's exchanges, for a test that needs a recorded body (a password it must type).
Map<String, Object?> fixtureRequest(
  String name, {
  required String state,
  required String path,
  String? then,
}) {
  final decoded = jsonDecode(
    File('test/fixtures/$name.generated.json').readAsStringSync(),
  ) as Map<String, Object?>;
  for (final e in decoded['exchanges']! as List<Object?>) {
    final exchange = e! as Map<String, Object?>;
    if (exchange['state'] == state &&
        exchange['path'] == path &&
        exchange['request'] != null &&
        (then == null || exchange['then'] == then)) {
      return exchange['request']! as Map<String, Object?>;
    }
  }
  throw StateError('no recorded request for $path in $state');
}

/// The fixture's response body for one exchange, for a test that asserts a figure the API sent.
Object? fixtureBody(String name, {required String state, required String path}) {
  final decoded = jsonDecode(
    File('test/fixtures/$name.generated.json').readAsStringSync(),
  ) as Map<String, Object?>;
  for (final e in decoded['exchanges']! as List<Object?>) {
    final exchange = e! as Map<String, Object?>;
    if (exchange['state'] == state && exchange['path'] == path && exchange['method'] == 'GET') {
      return exchange['body'];
    }
  }
  throw StateError('no recorded response for $path in $state');
}
