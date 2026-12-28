import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// The debt plan and debt detail, rendered from `debt.generated.json` (MobilePlansFixtureIT): every
/// variant of both screens, the plan's states, and the three sheets. **Read them.**
void main() => runGoldens(scenarios);

Future<void> _openPlan(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Debt plan');
}

Future<TestPhone> planPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) => plansPhone(tester, v, file: 'debt', open: _openPlan, state: state, who: who);

/// The detail of the debt on rung 1 (the Visa in `plans`).
Future<TestPhone> detailPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) async {
  final phone = await planPhone(tester, v, state: state, who: who);
  await tapText(tester, 'Your debts, in order');
  await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
  return phone;
}

/// The mortgage paid through a $2,100 bill, added last in the recording.
Future<TestPhone> mortgagePhone(WidgetTester tester, Variant v, {required String state}) async {
  final phone = await planPhone(tester, v, state: state);
  await tapVisible(tester, find.bySemanticsLabel('Open Mortgage'));
  return phone;
}

/// The payment preview for any debt, with the #176 fields given.
HistoryAnswer? Function(String, Uri, Object?) _preview(Map<String, Object?> extra) =>
    (method, uri, body) {
      if (method != 'POST' || !uri.path.endsWith('/payments/preview')) return null;
      return (
        status: 200,
        body: {
          'currency': 'USD',
          'interest': '10.0000',
          'principal': '435.0000',
          'balanceBefore': '5000.0000',
          'balanceAfter': '4565.0000',
          ...extra,
        },
      );
    };

final List<Scenario> scenarios = [
  const Scenario('debt-plan', everyWay, planPhone),

  Scenario('debt-plan-chart', everyWay, (tester, v) async {
    final phone = await planPhone(tester, v);
    await scrollTo(tester, 'Balance to zero');
    return phone;
  }),

  Scenario('debt-plan-groups', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v);
    await tapText(tester, 'More about this plan');
    await scrollTo(tester, 'By type');
    return phone;
  }),

  Scenario('debt-plan-saved', everyWay, (tester, v) async {
    final phone = await planPhone(tester, v);
    await tapText(tester, 'More about this plan');
    await scrollTo(tester, 'Interest: before and after');
    return phone;
  }),

  Scenario('debt-plan-compare', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v);
    await tapText(tester, 'More about this plan');
    await scrollTo(tester, 'Highest rate first or smallest first');
    return phone;
  }),

  Scenario('debt-plan-interest', [light, dark, large], (tester, v) async {
    final phone = await planPhone(tester, v);
    await scrollTo(tester, 'Interest');
    return phone;
  }),

  Scenario('debt-plan-ladder', everyWay, (tester, v) async {
    final phone = await planPhone(tester, v);
    await scrollTo(tester, 'Your debts, in order');
    return phone;
  }),

  Scenario('debt-plan-custom', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v, state: 'custom');
    await scrollTo(tester, 'Your debts, in order');
    return phone;
  }),

  Scenario('debt-plan-custom-chart', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v, state: 'custom');
    await scrollTo(tester, 'Balance to zero');
    return phone;
  }),

  Scenario('debt-plan-extra-exceeds-left', bothThemes, (tester, v) {
    return planPhone(tester, v, state: 'amount');
  }),

  Scenario('debt-plan-minimums-alone', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v, state: 'minimums');
    await scrollTo(tester, 'Balance to zero');
    return phone;
  }),

  Scenario('debt-plan-unranked-stale', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v, state: 'stale-added');
    await scrollTo(tester, 'Your debts, in order');
    return phone;
  }),

  Scenario('debt-plan-empty', bothThemes, (tester, v) => planPhone(tester, v, state: 'empty')),

  Scenario('debt-plan-viewer', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v, state: 'viewer', who: 'viewer');
    await scrollTo(tester, 'Your debts, in order');
    return phone;
  }),

  Scenario('debt-plan-offline-stale', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),

  Scenario('debt-plan-error', bothThemes, (tester, v) {
    return errorPhone(
      tester,
      v,
      file: 'debt',
      beforeOpen: (tester) => tapText(tester, 'More'),
      open: (tester) => tapText(tester, 'Debt plan'),
    );
  }),

  Scenario('debt-plan-amount', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v);
    await tapVisible(tester, find.bySemanticsLabel('Change the extra'));
    return phone;
  }),

  Scenario('debt-add', bothThemes, (tester, v) async {
    final phone = await planPhone(tester, v);
    await tapText(tester, 'Add a debt');
    return phone;
  }),

  const Scenario('debt-detail', everyWay, detailPhone),

  Scenario('debt-detail-chart', everyWay, (tester, v) async {
    final phone = await detailPhone(tester, v);
    await scrollTo(tester, 'Balance over time');
    return phone;
  }),

  Scenario('debt-detail-in-your-plan', bothThemes, (tester, v) async {
    final phone = TestPhone(
      server: FixtureServer.load('debt', state: 'plans')..transform = withInYourPlan,
    )..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openPlan(tester);
    await tapText(tester, 'Your debts, in order');
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    await scrollTo(tester, 'Balance over time');
    return phone;
  }),

  Scenario('debt-detail-history', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v);
    await tapText(tester, 'Payments');
    await scrollTo(tester, 'Payment history');
    return phone;
  }),

  Scenario('debt-detail-terms', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v);
    await tapText(tester, 'Terms');
    return phone;
  }),

  // The ⓘ "How is this worked out?" toggle, opened (the closed state is in every scenario above).
  Scenario('debt-detail-help-open', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v);
    await tapText(tester, 'Terms');
    await tester.tap(find.byIcon(Icons.info_outline).first);
    await tester.pumpAndSettle();
    return phone;
  }),

  Scenario('debt-detail-estimated', bothThemes, (tester, v) {
    return detailPhone(tester, v, state: 'debt-added');
  }),

  Scenario('debt-detail-stale', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v, state: 'stale-added');
    await scrollTo(tester, 'Balance now');
    return phone;
  }),

  Scenario('debt-detail-split-question', everyWay, (tester, v) async {
    final phone = await mortgagePhone(tester, v, state: 'mortgage');
    await tapText(tester, 'Terms');
    await scrollTo(tester, 'What the bill pays');
    return phone;
  }),

  Scenario('debt-detail-split-answered', bothThemes, (tester, v) async {
    final phone = await mortgagePhone(tester, v, state: 'mortgage-answered');
    await tapText(tester, 'Terms');
    await scrollTo(tester, 'Loan terms');
    return phone;
  }),

  Scenario('debt-edit-terms-bill-extra', bothThemes, (tester, v) async {
    final phone = await mortgagePhone(tester, v, state: 'mortgage-answered');
    await tapText(tester, 'Edit terms');
    // The sheet's list builds its rows lazily: scroll its own vertical list until the field is built.
    await tester.scrollUntilVisible(
      find.text('Extra you pay on top of the bill'),
      100,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
      maxScrolls: 30,
    );
    await settle(tester);
    return phone;
  }),

  Scenario('debt-detail-schedule', bothThemes, (tester, v) async {
    final phone = await mortgagePhone(tester, v, state: 'mortgage-answered');
    await tapText(tester, 'Schedule');
    await tapText(tester, 'Show the schedule');
    await tapVisible(tester, find.textContaining('2026: paid').first);
    await scrollTo(tester, 'Schedule');
    return phone;
  }),

  Scenario('debt-detail-viewer', bothThemes, (tester, v) {
    return detailPhone(tester, v, state: 'viewer', who: 'viewer');
  }),

  Scenario('debt-edit-terms', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v);
    await tapText(tester, 'Edit terms');
    return phone;
  }),

  Scenario('log-payment', everyWay, (tester, v) async {
    final phone = await detailPhone(tester, v);
    await tapText(tester, 'Log a payment');
    await settlePreview(tester);
    return phone;
  }),

  // #176: the debt's bill already paid this date: the double-count guard, in the alert style.
  Scenario('log-payment-already-recorded', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v);
    (phone.server as FixtureServer).intercept = _preview({
      'paidByItsBill': {'amount': '445.0000', 'paidDate': '2026-08-07', 'dueDate': '2026-08-07'},
    });
    await tapText(tester, 'Log a payment');
    await settlePreview(tester);
    await revealIn(tester, find.text('This is another payment'));
    return phone;
  }),

  // #176: a payment near none of the bill's dates: the question, and its two answers together.
  Scenario('log-payment-is-this-the-payment', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v);
    (phone.server as FixtureServer).intercept = _preview({'possibleDueDate': '2026-09-07'});
    await tapText(tester, 'Log a payment');
    await settlePreview(tester);
    await revealIn(tester, find.text("No, it's extra"));
    return phone;
  }),

  Scenario('confirm-estimate', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v, state: 'debt-added');
    await tapText(tester, 'Confirm the balance');
    return phone;
  }),

  Scenario('confirm-stale', bothThemes, (tester, v) async {
    final phone = await detailPhone(tester, v, state: 'stale-added');
    await tapText(tester, 'Confirm the balance');
    return phone;
  }),
];
