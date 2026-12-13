import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/envelopes/domain/requests.dart';
import 'package:budget_owl/features/transactions/domain/requests.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';

import 'recorded.dart';

/// Money flow's bodies and responses (money-flow.md), checked against what the real API took and
/// answered — the web's `envelope-patch.ts`, `bill-patch.ts` and `transaction-patch.ts`.
void main() {
  final envelopes = Recorded('envelopes');
  final bills = Recorded('bills');
  final today = CalendarDate.parse('2026-08-20');

  group('the bodies', () {
    test('"Paid with" sends the account beside the amount, and nothing when none is chosen', () {
      expect(
        createEntryBody(
          EntryForm(amount: '12.50', date: today, paidFromAccountId: 'acc-everyday-checking'),
        ),
        envelopes.sent('money-flow', 'POST', '/api/envelopes/env-2026-08-01-groceries/entries'),
      );
      expect(
        createEntryBody(EntryForm(amount: '12.50', date: today)),
        envelopes.sent('envelopes', 'POST', '/api/envelopes/env-2026-08-01-groceries/entries'),
      );
    });

    test('"Put in envelope" names the transaction and nothing else', () {
      expect(
        putInEnvelopeBody('txn-2026-08-18-everyday-checking-23-8000'),
        envelopes.sent('paid-with', 'POST', '/api/envelopes/env-2026-08-01-eating-out/entries'),
      );
    });

    test('"Paid from" on the payment sheet and on one-tap Mark paid', () {
      expect(
        Recorded.withoutFlags(
          paidBody(actualAmount: '48', paidDate: today, paidFromAccountId: 'acc-0001'),
        ),
        bills.sent('paycheck-undone', 'PUT', '/api/bills/bil-0002/occurrences/2026-08-12'),
      );
      expect(
        Recorded.withoutFlags(markPaidBody(today, paidFromAccountId: 'acc-0001')),
        bills.sent('paid-from', 'PUT', '/api/bills/bil-0009/occurrences/2026-08-09'),
      );
      // None chosen on the different-amount sheet keeps whatever is already linked, and still
      // asks for a transaction behind the payment (#115).
      expect(paidBody(actualAmount: '48', paidDate: today), {
        'status': 'PAID',
        'actualAmount': '48',
        'paidDate': '2026-08-20',
        'requireTransaction': true,
      });
    });

    test('"Envelope" goes with money leaving, and is dropped when the direction changed', () {
      TransactionForm form(Direction direction) => TransactionForm(
        accountId: 'acc-everyday-checking',
        date: today,
        direction: direction,
        amount: const ValidAmount('9.75'),
        envelopeId: 'env-2026-08-01-eating-out',
      );
      expect(
        createTransactionBody(form(Direction.out)),
        envelopes.sent('put-in', 'POST', '/api/transactions'),
      );
      expect(createTransactionBody(form(Direction.into)), isNot(contains('envelopeId')));
    });
  });

  group('the responses', () {
    JsonMap row(Recorded file, String state, String path, bool Function(JsonMap) which) =>
        file.answer(state, path).objects('content').firstWhere(which);

    test('an entry says what paid it and whether it recorded that', () {
      const log = '/api/envelopes/env-2026-08-01-groceries/entries?page=0&size=50';
      final recorded = EnvelopeEntry.fromJson(
        row(envelopes, 'paid-with', log, (e) => e['amount'] == '12.5000'),
      );
      final linked = EnvelopeEntry.fromJson(
        row(envelopes, 'paid-with', log, (e) => e['amount'] == '54.2000'),
      );

      expect(recorded.transactionId, 'txn-2026-08-20-everyday-checking-12-5000');
      expect(recorded.paidFromAccountName, 'Everyday Checking');
      expect(recorded.recordedTransaction, isTrue);
      expect(linked.paidFromAccountName, 'Everyday Checking');
      expect(linked.recordedTransaction, isFalse);
    });

    test('an occurrence says what paid it and whether it recorded that', () {
      final phone = BillsPage.fromJson(
        bills.answer('paid-from', '/api/bills?period=2026-08&includeInactive=true'),
      ).active.firstWhere((b) => b.name == 'Phone').occurrences.single;

      expect(phone.transactionId, 'gen-0006');
      expect(phone.paidFromAccountId, 'acc-0001');
      expect(phone.paidFromAccountName, 'Everyday Checking');
      expect(phone.recordedTransaction, isTrue);
      expect(phone.linkedElsewhere, isFalse);
    });

    test('a transaction carries what it fulfils, and only unfiled spending can be put in an '
        'envelope', () {
      const ledger = '/api/transactions?page=0&size=50';
      final filed = Transaction.fromJson(
        row(envelopes, 'put-in', ledger, (t) => t['payeeName'] == 'Corner Kitchen'),
      );
      final unfiled = Transaction.fromJson(
        row(envelopes, 'paid-with', ledger, (t) => t['payeeName'] == 'Corner Kitchen'),
      );
      final paysBill = Transaction.fromJson(
        row(bills, 'paid-from', ledger, (t) => t['payeeName'] == 'Phone'),
      );

      expect(filed.envelope?.name, 'Eating Out');
      expect(filed.envelope?.period, '2026-08');
      expect(paysBill.bill?.name, 'Phone');
      expect(paysBill.bill?.dueDate, CalendarDate.parse('2026-08-12'));
      expect(unfiled.canPutInEnvelope('USD'), isTrue);
      expect(unfiled.canPutInEnvelope('EUR'), isFalse, reason: 'not the envelopes currency');
      expect(filed.canPutInEnvelope('USD'), isFalse);
      expect(paysBill.canPutInEnvelope('USD'), isFalse);
    });

    test('a server older than money flow sends none of it, and that reads as none', () {
      const fields = ['transactionId', 'paidFromAccountId', 'paidFromAccountName'];
      final entry = {
        ...row(
          envelopes,
          'paid-with',
          '/api/envelopes/env-2026-08-01-groceries/entries?page=0&size=50',
          (e) => e['amount'] == '12.5000',
        ),
      }..removeWhere((key, _) => [...fields, 'recordedTransaction'].contains(key));
      final transaction = {
        ...row(
          envelopes,
          'put-in',
          '/api/transactions?page=0&size=50',
          (t) => t['payeeName'] == 'Corner Kitchen',
        ),
      }..removeWhere((key, _) => key == 'envelope' || key == 'bill');

      final older = EnvelopeEntry.fromJson(entry);
      expect(older.paidFromAccountName, isNull);
      expect(older.recordedTransaction, isFalse);
      expect(Transaction.fromJson(transaction).envelope, isNull);
    });
  });

  group('errors have their own words', () {
    final l = AppLocalizationsEn();
    String said(int status, Map<String, Object?> problem) =>
        errorText(l, AppError.fromProblem(status, problem), 'en_US');

    test('an archived account, one in another currency, and one not in the household', () {
      expect(said(409, {'code': 'account-archived'}), l.error_account_archived);
      expect(
        said(400, {
          'code': 'validation-failed',
          'params': {'field': 'paidFromAccountId', 'reason': 'currency-mismatch'},
        }),
        l.error_validation_failed_currency_mismatch,
      );
      expect(said(404, {'code': 'not-found'}), l.error_not_found);
    });
  });
}
