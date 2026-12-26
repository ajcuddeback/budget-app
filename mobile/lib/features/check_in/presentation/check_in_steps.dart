import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bank/presentation/bank_questions.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/presentation/bill_questions.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/check_in/domain/requests.dart';
import 'package:budget_owl/features/check_in/presentation/check_in_text.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/pay_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// What a step may do. Every write goes back to the screen, which holds the one write in flight
/// and decides what a refusal means.
abstract interface class CheckInActions {
  /// A draft, and a role that may answer it. A `VIEWER` gets no control at all.
  bool get editable;

  /// [editable], online, and nothing else being saved.
  bool get enabled;

  String? staleFor(Item item);

  bool prompted(Item item);

  void answer(Item item, Body body);

  void togglePrompt(Item item, {required bool value});

  void pickCategory(Item item);

  void toggleRemember(Item item, {required bool value});

  void pickBill(Item item);

  /// *Mark paid* on an overdue bill: asks how it was paid, then answers (#115).
  void chooseHowPaid(Item item);

  /// The open account's name for [id], or null while the accounts are unread or it is gone.
  String? accountName(String id);

  /// Bills & Income's Mark received, outside the draft (ADR-0044).
  void receive(IncomeLine line);

  void allocate(Choice choice);

  /// Saves the same allocation with [accountId] as the account it comes out of; `''` is none.
  void allocateFrom(Choice choice, String accountId);

  /// The accounts the surplus may come out of for [choice]: empty for a roll-over, for a goal kept
  /// in no account, and while the accounts or goals are unread. The server still decides.
  List<Account> surplusAccounts(Choice choice);

  /// Whether **Pay it now** and **Not yet** are offered: a role that may write, online, and
  /// nothing else being saved. Not tied to the draft: paying a card is not an answer (#66).
  bool get canPayCards;

  /// The cards the person said *Not yet* to, for as long as this screen is open. Nothing is
  /// stored: the question comes back next week if it still applies.
  Set<String> get notYet;

  /// Opens **Pay a card** on [due]'s card.
  void payCard(CardDue due);

  void dismissCard(CardDue due);

  void finish();

  void discard();

  void open(String route);
}

/// One shown step, as one screen (weekly-check-in.md, "Mobile: one step per screen").
class StepSection extends StatelessWidget {
  const StepSection({
    required this.step,
    required this.number,
    required this.soFar,
    required this.billChoices,
    required this.actions,
    this.oneTime = const {},
    this.bankQuestions = false,
    this.billQuestions = 0,
    super.key,
  });

  /// Open bill questions (#163), counted in What's new's heading and status.
  final int billQuestions;

  /// The bank has asked "Same one?" since this screen opened.
  final bool bankQuestions;

  /// Ids of the one-time bills and income sources, tagged *One time* (#104). Empty when not known.
  final Set<String> oneTime;

  final CheckInStep step;

  /// Its position among the shown steps, from 1.
  final int number;
  final bool soFar;
  final List<BillChoice> billChoices;
  final CheckInActions actions;

  int get _extra => step.step == StepName.whatsNew ? billQuestions : 0;

  @override
  Widget build(BuildContext context) {
    final words = CheckInWords(context);
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Semantics(
                header: true,
                child: Text(
                  context.l10n.checkIn_stepNumbered(words.count(number), words.stepName(step.step)),
                  style: text.labelLarge?.copyWith(color: context.colors.muted),
                ),
              ),
              Tag(words.stepStatus(step, extra: _extra)),
            ],
          ),
          const SizedBox(height: SpaceTokens.s2),
          Semantics(
            header: true,
            child: Text(words.heading(step, extra: _extra), style: text.titleLarge),
          ),
          const SizedBox(height: SpaceTokens.s3),
          // The theme gives cards no margin, so the step spaces its parts.
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s3,
            children: switch (step.step) {
              StepName.whatsNew => _whatsNew(context, words),
              StepName.categorize => _categorize(context, words),
              StepName.bills => _bills(context, words),
              StepName.nextWeek => _nextWeek(context, words),
            },
          ),
        ],
      ),
    );
  }

  // ------------------------------------------------------------------------- 1 · what's new

  List<Widget> _whatsNew(BuildContext context, CheckInWords words) {
    final l = context.l10n;
    final income = step.income ?? const <IncomeLine>[];
    return [
      if (step.items.isNotEmpty || bankQuestions) GroupTitle(l.checkIn_whatsNew_needsYou),
      for (final item in step.items)
        ItemCard(
          item: item,
          kindLabel: item.kind == ItemKind.unusualCharge
              ? l.checkIn_odd_heading
              : l.checkIn_overdue_heading,
          title: item.payeeName ?? item.billName,
          tag: item.billId != null && oneTime.contains(item.billId) ? l.bills_kind_ONE_TIME : null,
          amount: item.amount,
          words: words,
          actions: actions,
          children: [
            if (words.reason(item) case final reason?) Muted(reason),
            if (item.kind == ItemKind.unusualCharge) Question(words.prepaid(item)),
            if (actions.editable) ...[
              if (item.debtPromptName != null && item.kind == ItemKind.overdueBill)
                _prompt(context, item),
              ChoiceRow([
                if (item.kind == ItemKind.unusualCharge) ...[
                  if (item.multiple != null)
                    _choice(item, l.checkIn_odd_yesPrepaid, AnswerChoice.prepaid, () {
                      actions.answer(item, choiceOnly(AnswerChoice.prepaid));
                    }),
                ] else ...[
                  _choice(
                    item,
                    l.checkIn_overdue_markPaid,
                    AnswerChoice.markPaid,
                    () => actions.chooseHowPaid(item),
                  ),
                  _choice(item, l.checkIn_overdue_skip, AnswerChoice.skip, () {
                    actions.answer(item, choiceOnly(AnswerChoice.skip));
                  }),
                ],
                _choice(item, l.checkIn_leaveIt, AnswerChoice.leave, () {
                  actions.answer(item, choiceOnly(AnswerChoice.leave));
                }),
              ]),
              if (item.answer?.choice == AnswerChoice.markPaid) Muted(_howPaid(l, item.answer!)),
            ] else if (item.answer != null)
              Muted(l.checkIn_chosen(words.choiceName(item.answer!.choice))),
          ],
        ),
      // The bank's "Same one?" questions, answered at once, outside the draft (rule 25).
      // The matcher's questions (ADR-0082) and the bill questions (#163), in the same list.
      if (bankQuestions) const _NeedsYouSections(),
      if (step.items.isNotEmpty) Muted(l.checkIn_whatsNew_quiet),
      if (income.isNotEmpty) GroupTitle(l.checkIn_whatsNew_forYourInfo),
      for (final line in income)
        InfoCard(
          title: line.received ? l.checkIn_income_heading : l.checkIn_income_headingNotYet,
          tag: oneTime.contains(line.incomeSourceId) ? l.bills_kind_ONE_TIME : null,
          lines: words.income(line),
          action: actions.editable && !line.received
              ? OutlinedButton(
                  onPressed: actions.enabled ? () => actions.receive(line) : null,
                  child: Text(l.checkIn_income_markReceived),
                )
              : null,
        ),
      if (actions.editable && income.any((line) => !line.received))
        Muted(l.checkIn_income_markReceivedNote),
    ];
  }

  // ------------------------------------------------------------------------- 2 · categorize

  List<Widget> _categorize(BuildContext context, CheckInWords words) {
    final l = context.l10n;
    final placed = step.items.where((i) => i.answer != null || i.preAnswer != null).length;
    final spending = step.weekSpending;
    return [
      Muted(l.checkIn_categorize_placed(words.count(placed), words.count(step.items.length))),
      for (final item in step.items)
        ItemCard(
          item: item,
          title: item.payeeName ?? '—',
          amount: item.amount,
          signed: true,
          words: words,
          actions: actions,
          tag: item.byRule ? l.checkIn_yourRule : null,
          children: [
            if (actions.editable) ...[
              ChoiceRow([
                _CategoryButton(item: item, actions: actions),
                _choice(item, l.checkIn_leaveIt, AnswerChoice.leave, () {
                  actions.answer(item, choiceOnly(AnswerChoice.leave));
                }),
              ]),
              if (item.payeeName != null)
                CheckboxListTile(
                  contentPadding: EdgeInsetsDirectional.zero,
                  controlAffinity: ListTileControlAffinity.leading,
                  value: item.answer?.remember ?? false,
                  onChanged: actions.enabled && item.chosenCategoryId != null
                      ? (value) => actions.toggleRemember(item, value: value ?? false)
                      : null,
                  title: Text(l.checkIn_categorize_always),
                ),
              if (words.replacesRule(item) case final replaces?) Muted(replaces),
            ] else
              Muted(
                item.chosenCategoryName ??
                    (item.answer?.choice == AnswerChoice.leave
                        ? l.checkIn_choiceName_LEAVE
                        : l.checkIn_categorize_choose),
              ),
          ],
        ),
      if ((step.more ?? 0) > 0)
        Wrap(
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Muted(l.checkIn_categorize_more(words.count(step.more!))),
            TextButton(
              onPressed: () => actions.open('/transactions'),
              child: Text(l.checkIn_categorize_moreLink),
            ),
          ],
        ),
      if (spending != null)
        InfoCard(
          title: l.checkIn_weekInOneLine,
          lines: [words.spent(spending, soFar: soFar)],
        ),
    ];
  }

  // ------------------------------------------------------------------------------ 3 · bills

  List<Widget> _bills(BuildContext context, CheckInWords words) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return [
      for (final item in step.items)
        ItemCard(
          item: item,
          kindLabel: item.question ? l.checkIn_bills_mapHeading : null,
          title: item.payeeName ?? '—',
          amount: item.amount,
          words: words,
          actions: actions,
          children: [
            if (words.reason(item) case final reason?) Question(reason),
            if (words.attachedTo(item) case final attached?) Muted(attached),
            if (actions.editable) ...[
              if (item.debtPromptName != null) _prompt(context, item),
              ChoiceRow([
                if (item.reason != ChargeReason.ruleMatch &&
                    (item.suggestedBillId != null ||
                        item.reason == ChargeReason.ruleOutsideTolerance))
                  _choice(
                    item,
                    item.reason == ChargeReason.recurring
                        ? l.checkIn_charge_mapIt
                        : l.checkIn_charge_attach,
                    AnswerChoice.attach,
                    () {
                      final body = attachSuggested(item, recordDebtPayment: actions.prompted(item));
                      if (body == null) {
                        actions.pickBill(item);
                      } else {
                        actions.answer(item, body);
                      }
                    },
                  ),
                if (billChoices.isNotEmpty)
                  OutlinedButton(
                    onPressed: actions.enabled ? () => actions.pickBill(item) : null,
                    child: Text(l.checkIn_charge_differentBill),
                  ),
                _choice(item, l.checkIn_charge_notABill, AnswerChoice.notABill, () {
                  actions.answer(item, choiceOnly(AnswerChoice.notABill));
                }),
                if (!item.question)
                  _choice(item, l.checkIn_leaveIt, AnswerChoice.leave, () {
                    actions.answer(item, choiceOnly(AnswerChoice.leave));
                  }),
              ]),
            ] else if (item.answer != null && item.answer!.choice != AnswerChoice.attach)
              Muted(l.checkIn_chosen(words.choiceName(item.answer!.choice))),
          ],
        ),
      if ((step.bills ?? const []).isNotEmpty)
        Card(
          child: Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (final line in step.bills!)
                  Padding(
                    padding: const EdgeInsetsDirectional.symmetric(
                      horizontal: SpaceTokens.s4,
                      vertical: SpaceTokens.s2,
                    ),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(line.billName, style: text.titleMedium),
                              if (oneTime.contains(line.billId)) ...[
                                const SizedBox(height: SpaceTokens.s1),
                                Tag(l.bills_kind_ONE_TIME),
                              ],
                              Text(
                                words.occurrence(line),
                                style: text.bodySmall?.copyWith(
                                  color: line.overdue
                                      ? context.palette.needsCategory
                                      : context.colors.muted,
                                ),
                              ),
                              if (line.payAtUrl != null)
                                PayLink(url: line.payAtUrl, host: line.payAtHost),
                            ],
                          ),
                        ),
                        const SizedBox(width: SpaceTokens.s2),
                        Amount(line.amount),
                      ],
                    ),
                  ),
              ],
            ),
          ),
        ),
      for (final due in step.cardsDue ?? const <CardDue>[])
        if (!actions.notYet.contains(due.accountId)) _cardQuestion(context, due),
      if (step.stillToPay case final still?)
        InfoCard(title: l.checkIn_bills_stillToPay, amount: still),
    ];
  }

  /// *"Did you pay Amex?"* (#66): a question to pay, never one the week waits on.
  Widget _cardQuestion(BuildContext context, CardDue due) {
    final l = context.l10n;
    final minimum = due.minimumPayment;
    return InfoCard(
      title: l.checkIn_bills_didYouPay(due.name),
      lines: [
        [
          l.checkIn_bills_cardOwes(context.money(due.owed), context.date(due.dueDate)),
          if (minimum != null) l.checkIn_bills_cardMinimum(context.money(minimum)),
        ].join(' '),
      ],
      action: actions.canPayCards
          ? Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              children: [
                Semantics(
                  label: '${l.checkIn_bills_payItNow} ${due.name}',
                  excludeSemantics: true,
                  button: true,
                  child: FilledButton(
                    onPressed: () => actions.payCard(due),
                    child: Text(l.checkIn_bills_payItNow),
                  ),
                ),
                Semantics(
                  label: '${l.checkIn_bills_notYet} ${due.name}',
                  excludeSemantics: true,
                  button: true,
                  child: OutlinedButton(
                    onPressed: () => actions.dismissCard(due),
                    child: Text(l.checkIn_bills_notYet),
                  ),
                ),
              ],
            )
          : null,
    );
  }

  // -------------------------------------------------------------------------- 4 · next week

  List<Widget> _nextWeek(BuildContext context, CheckInWords words) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final figures = step.figures;
    final allocation = step.allocation;
    final offers =
        figures != null && figures.hasSurplus && allocation != null && figures.surplusWire != null;
    final rolled = allocation?.answer?.choice == AnswerChoice.rollOver;
    final figure = figures == null
        ? null
        : rolled && figures.rolledOver != null
        ? figures.rolledOver
        : figures.base;
    final perDay = figures == null
        ? null
        : rolled && figures.rolledPerDay != null
        ? figures.rolledPerDay
        : figures.basePerDay;
    return [
      if (words.targetLine(figures) case final target?) Muted(target),
      if (offers) ...[
        Semantics(header: true, child: Text(l.checkIn_next_where, style: text.titleMedium)),
        if (!figures.surplusAllocatable) Muted(l.checkIn_next_short),
        if (actions.staleFor(allocation) case final stale?) StaleMark(stale),
        // Nothing is preselected: the canvas's tick on a debt would make the step's only decision
        // for the person (weekly-check-in.md, "Where the surplus goes").
        RadioGroup<Choice>(
          groupValue: _allocated(allocation, step.choices ?? const []),
          onChanged: (choice) {
            if (choice != null && actions.enabled) actions.allocate(choice);
          },
          child: Column(
            spacing: SpaceTokens.s2,
            children: [
              for (final choice in step.choices ?? const <Choice>[])
                Card(
                  child: RadioListTile<Choice>(
                    value: choice,
                    enabled: actions.editable && actions.enabled,
                    title: Text(words.choiceLabel(choice), style: text.titleMedium),
                    subtitle: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        for (final effect in words.choiceEffect(
                          choice,
                          figures,
                          account: _sourceName(allocation, choice),
                        ))
                          Text(effect),
                      ],
                    ),
                  ),
                ),
            ],
          ),
        ),
        ?_from(context, _allocated(allocation, step.choices ?? const [])),
      ],
      if (figure != null && perDay != null)
        // Replaced from the server's answer after each save, never worked out here; announced
        // when it changes.
        Semantics(
          liveRegion: true,
          container: true,
          child: Card(
            child: Padding(
              padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    l.checkIn_next_youCanSpend.toUpperCase(),
                    style: text.labelSmall?.copyWith(color: context.colors.muted),
                  ),
                  const SizedBox(height: SpaceTokens.s1),
                  Text(
                    words.money(figure),
                    textDirection: context.amountDirection,
                    style: text.displaySmall?.copyWith(
                      color: figure.isNegative ? context.palette.needsCategory : null,
                    ),
                  ),
                  Text(
                    l.checkIn_next_perDayPhone(words.money(perDay)),
                    style: text.bodyMedium?.copyWith(color: context.colors.muted),
                  ),
                  if (figure.isNegative) Muted(l.checkIn_next_negative),
                ],
              ),
            ),
          ),
        ),
      if (words.dueNextWeek(step.dueNextWeek ?? const []) case final due?) Muted(due),
      if (words.streak(step.streak) case final streak?) Muted(streak),
      if (actions.editable) ...[
        FilledButton(
          onPressed: actions.enabled ? actions.finish : null,
          child: Text(l.checkIn_finishMobile),
        ),
        TextButton(
          onPressed: actions.enabled ? actions.discard : null,
          child: Text(l.checkIn_discard),
        ),
      ],
    ];
  }

  /// The name of the account the saved answer takes the surplus from, when it is this [choice]'s.
  String? _sourceName(Item? allocation, Choice choice) {
    final answer = allocation?.answer;
    final id = answer?.accountId;
    if (id == null || _allocated(allocation, [choice]) == null) return null;
    for (final account in actions.surplusAccounts(choice)) {
      if (account.id == id) return account.name;
    }
    return null;
  }

  /// "From": the optional account the surplus comes out of, under the choice made (#88, #89).
  Widget? _from(BuildContext context, Choice? chosen) {
    if (chosen == null || !actions.editable) return null;
    final accounts = actions.surplusAccounts(chosen);
    if (accounts.isEmpty) return null;
    final l = context.l10n;
    final saved = step.allocation?.answer?.accountId;
    final value = accounts.any((a) => a.id == saved) ? saved! : '';
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
      child: DropdownButtonFormField<String>(
        key: ValueKey('surplus-from-$value'),
        initialValue: value,
        isExpanded: true,
        decoration: InputDecoration(labelText: l.checkIn_surplus_from),
        items: [
          DropdownMenuItem(value: '', child: Text(l.checkIn_surplus_fromNone)),
          for (final account in accounts)
            DropdownMenuItem(value: account.id, child: Text(account.label)),
        ],
        onChanged: actions.enabled ? (id) => actions.allocateFrom(chosen, id ?? '') : null,
      ),
    );
  }

  Choice? _allocated(Item? allocation, List<Choice> choices) {
    final answer = allocation?.answer;
    if (answer == null) return null;
    for (final choice in choices) {
      if (choice.choice != answer.choice) continue;
      if (choice.choice == AnswerChoice.debt && choice.debtId != answer.debtId) continue;
      if (choice.choice == AnswerChoice.goal && choice.goalId != answer.goalId) continue;
      return choice;
    }
    return null;
  }

  // ---------------------------------------------------------------------------------- parts

  /// What the saved *Mark paid* will do at Finish, from the answer the server returned.
  String _howPaid(AppLocalizations l, Answer answer) {
    final account = answer.paidFromAccountId;
    if (account != null) return l.checkIn_phone_paidFrom(actions.accountName(account) ?? '');
    if (answer.transactionId != null) return l.checkIn_phone_usingTransaction;
    // A bare answer from a phone a release behind: still valid, and said plainly.
    return l.bills_paidNoTransaction;
  }

  Widget _prompt(BuildContext context, Item item) {
    final box = CheckboxListTile(
      contentPadding: EdgeInsetsDirectional.zero,
      controlAffinity: ListTileControlAffinity.leading,
      value: actions.prompted(item),
      onChanged: actions.enabled
          ? (value) => actions.togglePrompt(item, value: value ?? false)
          : null,
      title: Text(context.l10n.checkIn_recordAgainst(item.debtPromptName!)),
    );
    final logged = item.debtLogged;
    if (logged == null) return box;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        CardNote(
          context.l10n.planLink_alreadyLogged(
            context.money(logged.amount),
            context.date(logged.date),
          ),
        ),
        box,
      ],
    );
  }

  Widget _choice(Item item, String label, AnswerChoice choice, VoidCallback onPressed) =>
      ChoiceButton(
        label: label,
        chosen: item.chosen == choice,
        onPressed: actions.enabled ? onPressed : null,
      );
}

/// "Choose a category", or the category chosen with a tick; opens the picker sheet.
class _CategoryButton extends StatelessWidget {
  const _CategoryButton({required this.item, required this.actions});

  final Item item;
  final CheckInActions actions;

  @override
  Widget build(BuildContext context) {
    final name = item.chosenCategoryName;
    return ChoiceButton(
      label: name ?? context.l10n.checkIn_categorize_choose,
      chosen: name != null,
      onPressed: actions.enabled ? () => actions.pickCategory(item) : null,
    );
  }
}

/// One question's card: what kind it is, the payee or bill, date and account, the amount, then
/// whatever the step adds.
class ItemCard extends StatelessWidget {
  const ItemCard({
    required this.item,
    required this.title,
    required this.words,
    required this.actions,
    required this.children,
    this.kindLabel,
    this.amount,
    this.signed = false,
    this.tag,
    super.key,
  });

  final Item item;
  final String? kindLabel;

  /// A payee from a bank file: its own text, never inside a sentence.
  final String? title;
  final Money? amount;

  /// Step 2 shows the signed amount (a deposit is a deposit); steps 1 and 3 a charge's size.
  final bool signed;
  final String? tag;
  final CheckInWords words;
  final CheckInActions actions;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final stale = actions.staleFor(item);
    final by = words.answeredBy(item);
    final shown = amount == null
        ? null
        : signed
        ? amount!
        : Money(amount!.amount.abs(), amount!.currency);
    return Card(
      shape: stale == null
          ? null
          : RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(RadiusTokens.md),
              side: BorderSide(color: context.colors.accentText, width: 2),
            ),
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (kindLabel != null)
              Text(
                kindLabel!.toUpperCase(),
                style: text.labelSmall?.copyWith(color: context.colors.muted),
              ),
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      if (title != null) Text(title!, style: text.titleMedium),
                      Text(
                        words.itemLine(item),
                        style: text.bodySmall?.copyWith(color: context.colors.muted),
                      ),
                    ],
                  ),
                ),
                if (shown != null) ...[const SizedBox(width: SpaceTokens.s2), Amount(shown)],
              ],
            ),
            if (tag != null) ...[const SizedBox(height: SpaceTokens.s1), Tag(tag!)],
            if (stale != null) StaleMark(stale),
            ...children,
            if (by != null) Muted(by),
          ],
        ),
      ),
    );
  }
}

/// A choice button that says when it is the one chosen, in words to a screen reader and with a
/// tick on screen — never by colour alone.
class ChoiceButton extends StatelessWidget {
  const ChoiceButton({required this.label, required this.chosen, this.onPressed, super.key});

  final String label;
  final bool chosen;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) => Semantics(
    selected: chosen,
    child: chosen
        ? FilledButton.icon(
            onPressed: onPressed,
            icon: const Icon(Icons.check, size: 18),
            label: Text(label),
          )
        : OutlinedButton(onPressed: onPressed, child: Text(label)),
  );
}

class ChoiceRow extends StatelessWidget {
  const ChoiceRow(this.children, {super.key});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
    child: Wrap(spacing: SpaceTokens.s2, runSpacing: SpaceTokens.s2, children: children),
  );
}

class InfoCard extends StatelessWidget {
  const InfoCard({
    required this.title,
    this.lines = const [],
    this.amount,
    this.action,
    this.tag,
    super.key,
  });

  final String title;
  final String? tag;
  final List<String> lines;
  final Money? amount;
  final Widget? action;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Card(
      color: context.colors.surface,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(title, style: text.titleMedium),
                  if (tag != null) ...[const SizedBox(height: SpaceTokens.s1), Tag(tag!)],
                  for (final line in lines) Text(line, style: text.bodyMedium),
                  if (action != null) ...[const SizedBox(height: SpaceTokens.s2), action!],
                ],
              ),
            ),
            if (amount != null) Amount(amount!),
          ],
        ),
      ),
    );
  }
}

/// An amount as the server sent it, in its own currency, reading in the language's direction.
class Amount extends StatelessWidget {
  const Amount(this.value, {super.key});

  final Money value;

  @override
  Widget build(BuildContext context) => Text(
    context.money(value),
    textDirection: context.amountDirection,
    style: Theme.of(context).textTheme.titleMedium
        ?.copyWith(fontFeatures: const [FontFeature.tabularFigures()]),
  );
}

class Tag extends StatelessWidget {
  const Tag(this.label, {super.key});

  final String label;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsetsDirectional.symmetric(
      horizontal: SpaceTokens.s2,
      vertical: SpaceTokens.s1,
    ),
    decoration: BoxDecoration(
      color: context.colors.surface,
      borderRadius: BorderRadius.circular(RadiusTokens.sm),
      border: Border.all(color: context.colors.divider),
    ),
    child: Text(label, style: Theme.of(context).textTheme.labelMedium),
  );
}

/// A group's label inside a step: what needs an answer, apart from what is only to know.
class GroupTitle extends StatelessWidget {
  const GroupTitle(this.label, {super.key});

  final String label;

  @override
  Widget build(BuildContext context) => Semantics(
    header: true,
    child: Text(
      label.toUpperCase(),
      style: Theme.of(context).textTheme.labelMedium?.copyWith(color: context.colors.muted),
    ),
  );
}

class Muted extends StatelessWidget {
  const Muted(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
    child: Text(
      text,
      style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: context.colors.muted),
    ),
  );
}

class Question extends StatelessWidget {
  const Question(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
    child: Text(text, style: Theme.of(context).textTheme.bodyLarge),
  );
}

/// Why a stale refusal named this item, in a sentence.
class StaleMark extends StatelessWidget {
  const StaleMark(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
    child: Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Icon(Icons.error_outline, size: 18, color: context.colors.accentText),
        const SizedBox(width: SpaceTokens.s1),
        Expanded(
          child: Text(
            text,
            style: Theme.of(context).textTheme.bodyMedium
                ?.copyWith(color: context.colors.accentText),
          ),
        ),
      ],
    ),
  );
}

/// The bank's "Same one?" questions, the matcher's and the bills' (#163), spaced as one list. Each
/// section draws nothing when it has nothing to ask, but a step's spacing would still open a gap for
/// it, so the three share one slot and only those with questions are spaced apart: no blank band
/// above the first question (#176). All three stay mounted, so a notice outlives its last question.
class _NeedsYouSections extends ConsumerWidget {
  const _NeedsYouSections();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final bank = ref.watch(bankQuestionsProvider).data?.content.isNotEmpty ?? false;
    final pairs = (ref.watch(bankPairsProvider).data?.needsYou ?? 0) > 0;
    final bills = (ref.watch(billMatchesProvider).data?.waiting ?? 0) > 0;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const BankQuestionsSection(gutter: false),
        SizedBox(height: bank && pairs ? SpaceTokens.s3 : 0),
        const BankPairInboxSection(gutter: false),
        SizedBox(height: (bank || pairs) && bills ? SpaceTokens.s3 : 0),
        const BillQuestionsSection(gutter: false),
      ],
    );
  }
}
