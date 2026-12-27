import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';

/// Small hand-built models for the unit tests of *Needs you* and Home's selection, in the shapes
/// the API sends (each goes through the real `fromJson`).

Map<String, Object?> due(
  String date, {
  String status = 'DUE',
  bool overdue = false,
  bool beforeStart = false,
  String amount = '98.0000',
}) => {
  'billId': 'b',
  'dueDate': date,
  'expectedAmount': amount,
  'status': status,
  'statusSource': 'PROJECTED',
  'recorded': false,
  'overdue': overdue,
  'surprising': false,
  'beforeStart': beforeStart,
};

Bill bill({
  String id = 'b1',
  String name = 'Phone',
  String? paidFrom,
  bool active = true,
  bool ended = false,
  (String, String)? debt,
  List<Map<String, Object?>> occurrences = const [],
}) => Bill.fromJson({
  'id': id,
  'name': name,
  'expectedAmount': '98.0000',
  'currency': 'USD',
  'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 5},
  'amountVaries': false,
  'active': active,
  'ended': ended,
  'paidFromAccountId': ?paidFrom,
  'paidFromAccountName': paidFrom == null ? null : 'Checking',
  if (debt case (final id, final name)) ...{'debtId': id, 'debtName': name},
  'occurrences': occurrences,
  'version': 1,
});

BillsPage page(List<Bill> bills) => BillsPage(
  content: bills,
  total: '0.0000',
  outstanding: '0.0000',
  overdue: '0.0000',
  currency: 'USD',
);

Account account(String id, {bool linked = false, bool archived = false, String currency = 'USD'}) =>
    Account.fromJson({
      'id': id,
      'name': 'Checking',
      'type': 'CHECKING',
      'currency': currency,
      'openingBalance': '0.0000',
      'balance': '10.0000',
      'archived': archived,
      'version': 0,
      if (linked) 'bank': {'openQuestions': 0},
    });

/// "Is this your Phone bill?", with [payable] choices that have a date to mark paid on.
BillAsk billAsk({required int payable, bool countExtra = false}) => BillAsk(
  id: 'ask-1',
  reason: AskReason.outOfRange,
  date: CalendarDate.parse('2026-08-19'),
  amount: Money.fromWire('184.6000', 'USD'),
  payeeName: 'PHONECO',
  choices: [
    for (var i = 0; i < (payable == 0 ? 1 : payable); i++)
      AskChoice(
        billId: 'b$i',
        billName: i == 0 ? 'Phone' : 'Internet',
        dueDate: payable == 0 ? null : CalendarDate.parse('2026-08-20'),
        low: Money.fromWire('98.0000', 'USD'),
        high: Money.fromWire('142.0000', 'USD'),
      ),
  ],
  countExtra: countExtra
      ? AskCountExtra(
          plannedExtraId: 'pe-1',
          month: '2026-08',
          amount: Money.fromWire('42.6000', 'USD'),
          debtName: 'Phone plan',
        )
      : null,
);

CardPaymentAsk cardPaymentAsk({required int cards}) => CardPaymentAsk(
  transactionId: 'txn-1',
  date: CalendarDate.parse('2026-08-02'),
  amount: Money.fromWire('-1400.0000', 'USD'),
  payeeName: 'VISA PAYMENT',
  accountName: 'Checking',
  cards: [(id: 'c1', name: 'Visa'), if (cards > 1) (id: 'c2', name: 'Amex')],
);
