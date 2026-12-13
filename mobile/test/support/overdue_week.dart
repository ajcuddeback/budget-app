import 'dart:convert';

import '../features/recorded.dart';
import 'fixture_server.dart';
import 'plan_link_shape.dart';

/// The item key of the overdue bill added to the recorded week.
const overdueItemKey = 'over.bill-rent-2026-08-10';

/// The recorded draft week with an overdue bill in step 1, carrying [answer] when there is one.
/// The recording has no overdue bill, so one is added (`OVERDUE_BILL` is a kind the server sends).
Map<String, Object?> overdueWeek(Map<String, Object?>? answer, {String? debt}) {
  final copy =
      jsonDecode(jsonEncode(Recorded('check-in').answer('draft', '/api/check-ins/current')))!
          as Map<String, Object?>;
  final steps = (copy['steps']! as List<Object?>).cast<Map<String, Object?>>();
  (steps.first['items']! as List<Object?>).add({
    'itemKey': overdueItemKey,
    'kind': 'OVERDUE_BILL',
    'question': true,
    'amount': {'amount': '1450.0000', 'currency': 'USD'},
    'billId': 'bill-rent',
    'billName': 'Rent',
    'dueDate': '2026-08-10',
    'expected': {'amount': '1450.0000', 'currency': 'USD'},
    'debtPrompt': debt == null ? null : {'debtName': debt},
    'answer': answer,
  });
  return copy;
}

/// Answers the check-in's week and the overdue bill's answer by hand, recording each body in
/// [sent]; everything else goes to [shape] (the bill's transaction picker) or the recordings.
void answerOverdueWeek(
  FixtureServer server,
  PlanLinkShape shape,
  List<Map<String, Object?>> sent, {
  String? debt,
  Map<String, Object?>? saved,
  HistoryAnswer? refuse,
  HistoryAnswer? finish,
}) {
  var answer = saved;
  var version = 0;
  server.intercept = (method, uri, body) {
    final path = uri.path;
    if (method == 'GET' && path == '/api/check-ins/current') {
      return (status: 200, body: overdueWeek(answer, debt: debt));
    }
    if (method == 'PUT' && path.endsWith('/answers/$overdueItemKey')) {
      if (refuse != null) return refuse;
      final given = (body! as Map).cast<String, Object?>();
      sent.add(given);
      answer = {
        'choice': given['choice'],
        'remember': false,
        'recordDebtPayment': given['recordDebtPayment'] ?? false,
        'byRule': false,
        'version': version++,
        'paidFromAccountId': given['paidFromAccountId'],
        'transactionId': given['transactionId'],
      };
      return (status: 200, body: overdueWeek(answer, debt: debt));
    }
    if (method == 'POST' && path.endsWith('/complete') && finish != null) return finish;
    return shape.answer(method, uri, body);
  };
}
