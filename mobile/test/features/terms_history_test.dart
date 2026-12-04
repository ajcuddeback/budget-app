import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/bills/domain/terms.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart';
import 'package:budget_owl/features/debt/domain/requests.dart' hide patchIsEmpty;
import 'package:budget_owl/features/debt/domain/terms.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:budget_owl/l10n/message_lookup.g.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_test/flutter_test.dart';

import '../support/terms_shape.dart';
import 'recorded.dart';

/// Bill amounts and debt terms are effective-dated (#61, ADR-0056): the wording of the two
/// histories, and the rules that decide when a date or month is sent. English, with real formats,
/// so a test reads what the household would. The twin of the web's `bill-terms.spec.ts` and
/// `debt-terms-history.spec.ts`.
void main() {
  final l = AppLocalizationsEn();
  const locale = 'en_US';
  final f = Formats(
    money: (wire, currency) => formatMoney(Money.fromWire(wire, currency), locale),
    month: (wire) => monthText(wire, locale),
    rate: (wire) => formatRate(wire, locale),
    date: (date) => date.medium(locale),
    count: (n) => '$n',
    message: (said) => lookupMessage(l, said.key, said.params)!,
  );

  List<BillTermsRow> bills(List<Map<String, Object?>> rows) => [
    for (final r in rows) BillTermsRow.fromJson(r),
  ];
  List<DebtTermsRow> debts(List<Map<String, Object?>> rows) => [
    for (final r in rows) DebtTermsRow.fromJson(r),
  ];

  group('the amount history', () {
    test('lists newest first, each row saying only what changed', () {
      final rows = billTermsHistory(bills(demoBillTerms()), f);

      expect([for (final r in rows) r.id], ['bt-3', 'bt-2', 'bt-1']);
      expect(rows[0].from, 'From Jan 15, 2027');
      // The amount did not move, only that it now varies.
      expect(rows[0].changes, [r'varies by $10.00']);
      expect(rows[1].from, 'From Mar 1, 2026');
      expect(rows[1].changes, [r'$120.00 → $135.00']);
      expect(rows[2].from, 'From the start');
      expect(rows[2].changes, [r'$120.00']);
    });

    test('only a later row can be removed: the first has always applied', () {
      final rows = billTermsHistory(bills(demoBillTerms()), f);
      expect([for (final r in rows) r.removable], [true, true, false]);
    });

    test('says when a bill stops varying, and when its tolerance moves', () {
      final rows = billTermsHistory(
        bills([
          billTermsRow('a', null, '50.0000', varies: true, tolerance: '5.0000'),
          billTermsRow('b', '2026-05-01', '50.0000', varies: true, tolerance: '8.0000'),
          billTermsRow('c', '2026-06-01', '50.0000'),
        ]),
        f,
      );
      expect(rows[0].changes, ['no longer varies']);
      expect(rows[1].changes, [r'varies by $5.00 → $8.00']);
      expect(rows[2].changes, [r'$50.00', r'varies by $5.00']);
    });

    test('600 and 600.0000 are the same amount: nothing changed, nothing said', () {
      final rows = billTermsHistory(
        bills([billTermsRow('a', null, '600'), billTermsRow('b', '2026-02-01', '600.0000')]),
        f,
      );
      expect(rows.first.changes, isEmpty);
    });

    test('keeps a very large amount exactly as the server sent it', () {
      final rows = billTermsHistory(
        bills([
          billTermsRow('a', null, '999999999999.9900'),
          billTermsRow('b', '2026-02-01', '999999999999.9800'),
        ]),
        f,
      );
      expect(rows.first.changes, [r'$999,999,999,999.99 → $999,999,999,999.98']);
    });

    test('reads the bare array the server sends, and refuses anything else', () {
      expect(
        decodeBillTerms(
          '[{"id":"x","effectiveFrom":null,"expectedAmount":"9.5000",'
          '"currency":"USD","amountVaries":false,"tolerance":null}]',
        ).single.effectiveFrom,
        isNull,
      );
      expect(() => decodeBillTerms('{"content":[]}'), throwsA(isA<UnexpectedJson>()));
      expect(
        () => decodeBillTerms('[{"id":"x","effectiveFrom":null,"expectedAmount":"x"}]'),
        throwsA(isA<UnexpectedJson>()),
      );
    });
  });

  group("the history of a debt's terms", () {
    test('lists newest first, naming the old and new figure of each change', () {
      final rows = debtTermsHistory(debts(demoDebtTerms()), f);

      expect([for (final r in rows) r.id], ['dt-3', 'dt-2', 'dt-1']);
      expect(rows[0].from, 'From January 2027');
      expect(rows[0].changes, [
        'rate 6.5% → 5.25%',
        r'minimum $1,450.00 → $1,380.00',
        'original term 360 months → 300 months',
        r'escrow $600.00 → $650.00',
        r'extra a month none → $100.00',
      ]);
      expect(rows[1].from, 'From January 2026');
      expect(rows[1].changes, [r'escrow $550.00 → $600.00']);
    });

    test('the first row lists what the debt started with, leaving out what is none', () {
      final rows = debtTermsHistory(debts(demoDebtTerms()), f);
      expect(rows.last.from, 'From the start');
      expect(rows.last.changes, [
        'rate 6.5%',
        r'minimum $1,450.00',
        'original term 360 months',
        r'escrow $550.00',
      ]);
    });

    test('a rate that is worked out says so, and a zero is the same as none', () {
      final rows = debtTermsHistory(
        debts([
          debtTermsRow('a', null, escrow: '0.0000'),
          debtTermsRow('b', '2026-04', apr: null, escrow: '0'),
        ]),
        f,
      );
      expect(rows.first.changes, ['rate 6.5% → worked out']);
    });

    test('removable on every row but the first', () {
      final rows = debtTermsHistory(debts(demoDebtTerms()), f);
      expect([for (final r in rows) r.removable], [true, true, false]);
    });

    test('reads a rate to six places and refuses a malformed one', () {
      expect(DebtTermsRow.fromJson(debtTermsRow('a', null, apr: '6.123456')).apr, '6.123456');
      expect(
        () => DebtTermsRow.fromJson(debtTermsRow('a', null, apr: '6.1234567')),
        throwsA(isA<UnexpectedJson>()),
      );
      expect(
        () => DebtTermsRow.fromJson(debtTermsRow('a', '2026-13')),
        throwsA(isA<UnexpectedJson>()),
      );
    });
  });

  group('when the date or month is sent', () {
    final recorded = Recorded('bills');
    final bill = BillsPage.fromJson(
      recorded.answer('plans', '/api/bills?period=2026-08&includeInactive=true'),
    ).content.first;
    BillForm form(Bill b, {String? amount, String? name, CalendarDate? from}) => BillForm(
      name: name ?? b.name,
      expectedAmount: amount ?? b.expectedAmount,
      schedule: ScheduleForm.of(b.schedule),
      categoryId: b.categoryId,
      amountVaries: b.amountVaries,
      tolerance: b.tolerance ?? '',
      paidFromAccountId: b.paidFromAccountId,
      payUrl: b.payUrl ?? '',
      effectiveFrom: from,
    );
    final from = CalendarDate.parse('2026-09-01');

    test('"From when?" travels beside a changed amount', () {
      final patch = billPatch(bill, form(bill, amount: '987.65', from: from));
      expect(patch['expectedAmount'], '987.65');
      expect(patch['effectiveFrom'], '2026-09-01');
      expect(billPatchChangesAmount(patch), isTrue);
    });

    test('...and beside the amount starting to vary, or its tolerance moving', () {
      final varies = BillForm(
        name: bill.name,
        expectedAmount: bill.expectedAmount,
        schedule: ScheduleForm.of(bill.schedule),
        categoryId: bill.categoryId,
        paidFromAccountId: bill.paidFromAccountId,
        payUrl: bill.payUrl ?? '',
        amountVaries: true,
        tolerance: '12',
        effectiveFrom: from,
      );
      final patch = billPatch(bill, varies);
      expect(patch['amountVaries'], true);
      expect(patch['effectiveFrom'], '2026-09-01');
    });

    test('a rename never carries a date: the server refuses a date with nothing to date', () {
      final patch = billPatch(bill, form(bill, name: '${bill.name} (new)', from: from));
      expect(patch.containsKey('effectiveFrom'), isFalse);
      expect(billPatchChangesAmount(patch), isFalse);
    });

    test('an unchanged amount typed as 600 and 600.0000 sends nothing', () {
      final same = '${bill.expectedAmount}00';
      expect(patchIsEmpty(billPatch(bill, form(bill, amount: same, from: from))), isTrue);
    });

    test('no date chosen sends none: the server reads it as today', () {
      expect(billPatch(bill, form(bill, amount: '987.65')).containsKey('effectiveFrom'), isFalse);
    });

    final debtRecorded = Recorded('debt');
    final visa = DebtList.fromJson(debtRecorded.answer('plans', '/api/debts?includeArchived=false'))
        .debts
        .firstWhere((d) => d.id == 'deb-0001');
    DebtForm debtForm({String? minimum, String? name, YearMonth? month}) {
      final base = DebtForm.of(visa);
      return DebtForm(
        name: name ?? base.name,
        type: base.type,
        servicer: base.servicer,
        currency: base.currency,
        balance: base.balance,
        balanceDate: base.balanceDate,
        apr: base.apr,
        aprSolved: base.aprSolved,
        minimumPayment: minimum ?? base.minimumPayment,
        originalBalance: base.originalBalance,
        accountId: base.accountId,
        billId: base.billId,
        payUrl: base.payUrl,
        extraPerMonth: base.extraPerMonth,
        originalTermMonths: base.originalTermMonths,
        noRollOver: base.noRollOver,
        effectiveMonth: month,
      );
    }

    final january = YearMonth(2027, 1);

    test('"From which month?" travels beside a changed minimum, as YYYY-MM', () {
      final patch = debtPatch(visa, debtForm(minimum: '999', month: january));
      expect(patch['minimumPayment'], '999');
      expect(patch['effectiveMonth'], '2027-01');
      expect(debtPatchChangesTerms(patch), isTrue);
    });

    test('a changed rate is a dated change, including handing it back to the solver', () {
      final base = DebtForm.of(visa);
      final released = DebtForm(
        name: base.name,
        type: base.type,
        balance: base.balance,
        balanceDate: base.balanceDate,
        minimumPayment: base.minimumPayment,
        aprSolved: true,
        effectiveMonth: january,
      );
      final patch = debtPatch(visa, released);
      expect(patch['apr'], isNull);
      expect(patch.containsKey('apr'), isTrue);
      expect(patch['effectiveMonth'], '2027-01');
    });

    test('a rename never carries a month', () {
      final patch = debtPatch(visa, debtForm(name: '${visa.name} 2', month: january));
      expect(patch.containsKey('effectiveMonth'), isFalse);
      expect(debtPatchChangesTerms(patch), isFalse);
    });

    test('no month chosen sends none: the server reads it as the current month', () {
      expect(debtPatch(visa, debtForm(minimum: '999')).containsKey('effectiveMonth'), isFalse);
    });
  });

  group('models tolerate the new fields', () {
    test('a bill and a debt from a server a release behind read as none', () {
      final bill = BillsPage.fromJson(
        Recorded('bills').answer('plans', '/api/bills?period=2026-08&includeInactive=true'),
      ).content.first;
      expect(bill.nextTermsChange, isNull);
      final debt = DebtList.fromJson(
        Recorded('debt').answer('plans', '/api/debts?includeArchived=false'),
      ).debts.first;
      expect(debt.nextTermsChange, isNull);
      expect(debt.paidOff, isFalse);
    });

    test('a scheduled change is read as a date, and as a month', () {
      final bills = Recorded('bills')
          .answer('plans', '/api/bills?period=2026-08&includeInactive=true');
      final billJson = (bills['content']! as List<Object?>).first! as Map<String, Object?>;
      expect(
        Bill.fromJson({...billJson, 'nextTermsChange': '2027-01-15'}).nextTermsChange,
        CalendarDate.parse('2027-01-15'),
      );
      final list = Recorded('debt').answer('plans', '/api/debts?includeArchived=false');
      final debtJson = (list['debts']! as List<Object?>).first! as Map<String, Object?>;
      final debt = Debt.fromJson({
        ...debtJson,
        'nextTermsChange': '2027-01',
        'paidOffAt': '2026-08-20T12:00:07Z',
      });
      expect(debt.nextTermsChange, '2027-01');
      expect(debt.paidOff, isTrue);
    });
  });

  group('the two refusals have words', () {
    String say(String code, {int status = 409}) =>
        errorText(l, AppError(kind: AppErrorKind.http, status: status, code: code), 'en_US');

    test('removing the first row', () {
      expect(
        say('terms-first-row-required'),
        'The first terms have always applied, so they stay. Remove a later change instead.',
      );
    });

    test('changing a paid-off debt', () {
      expect(say('debt-paid-off'), "This debt is paid off, so its terms can't be changed.");
    });
  });
}
