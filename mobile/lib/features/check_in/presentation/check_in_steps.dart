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
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/mascot_note.dart';
import 'package:budget_owl/shared/widgets/pay_link.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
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

  /// Files [item] under the chip's category.
  void chooseCategory(Item item, String categoryId);

  /// *Other…*: the category sheet.
  void pickCategory(Item item);

  /// *Remember these shops next time*: on when every row filed so far is remembered, or as last
  /// flipped on this screen.
  bool get rememberShops;

  /// Gives the existing *Always file … here* to every row filed so far.
  void setRememberShops({required bool value});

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
    this.surplus,
    this.progress = '',
    this.mascot = true,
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

  /// Step 4's figures, for step 2's *"$63.00 under your weekly figure."*
  final Figures? surplus;

  /// "2 of 3 answered", beside Finish.
  final String progress;

  /// Whether the streak may be the mascot's moment; not when the mascot already says nothing is
  /// new.
  final bool mascot;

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
          Row(
            children: [
              StepMark(number: number, done: step.answered),
              const SizedBox(width: SpaceTokens.s3),
              Expanded(
                child: Semantics(
                  header: true,
                  child: Text(words.heading(step, extra: _extra), style: text.titleLarge),
                ),
              ),
              if (step.step == StepName.whatsNew) ...[
                const SizedBox(width: SpaceTokens.s2),
                StatusChip(
                  tone: step.answered ? ChipTone.positive : ChipTone.accent,
                  label: words.stepStatus(step, extra: _extra),
                ),
              ],
            ],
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
          note: _note(l, item),
          children: [
            if (words.reason(item) case final reason?) Muted(reason),
            if (item.kind == ItemKind.unusualCharge) Question(words.prepaid(item)),
            if (actions.editable) ...[
              if (item.debtPromptName != null && item.kind == ItemKind.overdueBill)
                _prompt(context, item),
              ChoiceRow([
                if (item.kind == ItemKind.unusualCharge) ...[
                  if (item.multiple != null)
                    _choice(
                      item,
                      l.checkIn_odd_yesPrepaid,
                      AnswerChoice.prepaid,
                      () => actions.answer(item, choiceOnly(AnswerChoice.prepaid)),
                      hint: _note(l, item),
                    ),
                ] else ...[
                  _choice(
                    item,
                    l.checkIn_overdue_markPaid,
                    AnswerChoice.markPaid,
                    () => actions.chooseHowPaid(item),
                    hint: _note(l, item),
                  ),
                  _choice(item, l.checkIn_overdue_skip, AnswerChoice.skip, () {
                    actions.answer(item, choiceOnly(AnswerChoice.skip));
                  }),
                ],
                _choice(item, l.checkIn_leaveIt, AnswerChoice.leave, () {
                  actions.answer(item, choiceOnly(AnswerChoice.leave));
                }),
              ]),
            ],
          ],
        ),
      // The bank's "Same one?" questions, answered at once, outside the draft (rule 25).
      // The matcher's questions (ADR-0082) and the bill questions (#163), in the same list.
      if (bankQuestions) const _NeedsYouSections(),
      if (step.items.isNotEmpty) Muted(l.checkIn_whatsNew_quiet),
      if (income.isNotEmpty) ...[
        GroupTitle(l.checkIn_whatsNew_forYourInfo),
        Muted(l.checkIn_whatsNew_justSoYouKnow),
      ],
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
    final spending = step.weekSpending;
    final against = words.surplus(surplus);
    return [
      Muted(l.checkIn_categorize_lede),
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
                for (final chip in item.categoryChips)
                  ChoiceChip(
                    label: Text(chip.name),
                    selected: item.chosenCategoryId == chip.id,
                    // Tapping the chosen one again answers again: how a stale mark is cleared.
                    onSelected: actions.enabled
                        ? (_) => actions.chooseCategory(item, chip.id)
                        : null,
                  ),
                if (item.categoryChips.isEmpty)
                  _CategoryButton(item: item, actions: actions)
                else
                  ActionChip(
                    label: Text(l.checkIn_categorize_other),
                    onPressed: actions.enabled ? () => actions.pickCategory(item) : null,
                  ),
                _choice(item, l.checkIn_leaveIt, AnswerChoice.leave, () {
                  actions.answer(item, choiceOnly(AnswerChoice.leave));
                }),
              ]),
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
      if (actions.editable && step.items.any((item) => item.payeeName != null))
        SwitchListTile(
          contentPadding: EdgeInsetsDirectional.zero,
          value: actions.rememberShops,
          onChanged: actions.enabled ? (value) => actions.setRememberShops(value: value) : null,
          title: Text(l.checkIn_categorize_rememberShops),
          subtitle: Text(l.checkIn_categorize_rememberShopsHint),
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
      if (spending != null) Muted(words.spent(spending, soFar: soFar)),
      if (against != null)
        Text(
          against.text,
          style: Theme.of(context).textTheme.bodyMedium
              ?.copyWith(color: against.over ? context.colors.negative : context.colors.ink2),
        ),
    ];
  }

  // ------------------------------------------------------------------------------ 3 · bills

  List<Widget> _bills(BuildContext context, CheckInWords words) {
    final l = context.l10n;
    return [
      for (final item in step.items)
        ItemCard(
          item: item,
          kindLabel: item.question ? l.checkIn_bills_mapHeading : l.checkIn_bills_matchedHeading,
          title: item.payeeName ?? '—',
          amount: item.amount,
          words: words,
          actions: actions,
          note: _note(l, item),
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
                    hint: _note(l, item),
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
            ],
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
                  _BillRow(line: line, oneTime: oneTime.contains(line.billId), words: words),
              ],
            ),
          ),
        ),
      for (final due in step.cardsDue ?? const <CardDue>[])
        if (!actions.notYet.contains(due.accountId)) _cardQuestion(context, due),
      if (step.stillToPay case final still?)
        Muted(l.checkIn_bills_stillToPayLine(words.money(still))),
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
    final c = context.colors;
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
    final due = words.dueNextWeek(step.dueNextWeek ?? const []);
    final streak = words.streak(step.streak);
    return [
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
      Card(
        color: c.surface,
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s5),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s2,
            children: [
              if (figure != null && perDay != null)
                // Replaced from the server's answer after each save, never worked out here;
                // announced when it changes.
                Semantics(
                  liveRegion: true,
                  container: true,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(l.checkIn_next_youCanSpend, style: text.titleMedium),
                      Text(
                        words.money(figure),
                        textDirection: context.amountDirection,
                        style: text.displaySmall?.copyWith(
                          fontFamily: FontTokens.display,
                          fontSize: TypeScaleTokens.hero,
                          color: figure.isNegative ? c.negative : null,
                        ),
                      ),
                      Text(
                        l.checkIn_next_perDay(words.money(perDay)),
                        style: text.bodyMedium?.copyWith(color: c.ink2),
                      ),
                      if (figure.isNegative) Muted(l.checkIn_next_negative),
                    ],
                  ),
                ),
              if (due != null) Muted(due),
              if (streak != null && mascot)
                MascotNote(title: streak, mood: MascotMood.happy, tone: MascotNoteTone.brand)
              else if (streak != null)
                Text(streak, style: text.bodyMedium?.copyWith(fontWeight: FontWeight.bold)),
              if (actions.editable) ...[
                FilledButton(
                  onPressed: actions.enabled ? actions.finish : null,
                  child: Text(l.checkIn_finish),
                ),
                Text(
                  progress,
                  textAlign: TextAlign.center,
                  style: text.bodySmall?.copyWith(color: c.ink2),
                ),
                TextButton(
                  onPressed: actions.enabled ? actions.discard : null,
                  child: Text(l.checkIn_discard),
                ),
              ],
            ],
          ),
        ),
      ),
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

  /// The card's note: what the primary answer moves, in the server's names. An attached charge
  /// marks a bill paid and records no new money; *Mark paid* names the account, or says it is
  /// still to choose.
  String? _note(AppLocalizations l, Item item) => switch (item.kind) {
    ItemKind.unusualCharge when item.multiple != null && item.billName != null =>
      l.checkIn_note_attach(item.billName!),
    ItemKind.overdueBill =>
      item.answer?.choice == AnswerChoice.markPaid
          ? _howPaid(l, item.answer!)
          : l.checkIn_note_markPaid,
    ItemKind.billCharge when item.reason != ChargeReason.ruleMatch && item.billName != null =>
      l.checkIn_note_attach(item.billName!),
    _ => null,
  };

  Widget _choice(
    Item item,
    String label,
    AnswerChoice choice,
    VoidCallback onPressed, {
    String? hint,
  }) => ChoiceButton(
    label: label,
    chosen: item.chosen == choice,
    hint: hint,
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

/// One question's card: the payee or bill, date and account, the amount, whatever the step adds,
/// then the note and what was said. With a [kindLabel] it is the shared inbox card, titled by it.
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
    this.note,
    super.key,
  });

  final Item item;
  final String? kindLabel;

  /// One line under the answers: what the primary answer moves.
  final String? note;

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
    // Said on the inbox cards; a filed row's chosen chip already says it.
    final said = kindLabel == null ? null : words.youSaid(item);
    final shown = amount == null
        ? null
        : signed
        ? amount!
        : Money(amount!.amount.abs(), amount!.currency);
    final avatar = item.payeeName == null
        ? null
        : PayeeAvatar(
            name: item.payeeName!,
            category: item.chosenCategoryName,
            size: AvatarSize.sm,
          );
    final rest = [
      if (tag != null) _tagChip(tag!),
      if (stale != null) StaleMark(stale),
      ...children,
      if (note != null)
        Padding(
          padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
          child: Text(note!, style: text.bodySmall?.copyWith(color: context.colors.ink3)),
        ),
      if (said != null) Muted(said),
      if (by != null) Muted(by),
    ];
    if (kindLabel case final label?) {
      return InboxItem(
        title: title ?? '—',
        detail: label,
        amount: shown == null ? null : context.money(shown),
        leading: avatar,
        // The card is painted, not a Material: the answers' list tiles ink on their own.
        child: Material(
          type: MaterialType.transparency,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [Muted(words.itemLine(item)), ...rest],
          ),
        ),
      );
    }
    final body = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (avatar != null) ...[avatar, const SizedBox(width: SpaceTokens.s3)],
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (title != null) Text(title!, style: text.titleMedium),
                  Text(
                    words.itemLine(item),
                    style: text.bodySmall?.copyWith(color: context.colors.ink2),
                  ),
                ],
              ),
            ),
            if (shown != null) ...[const SizedBox(width: SpaceTokens.s2), Amount(shown)],
          ],
        ),
        ...rest,
      ],
    );
    return Card(
      shape: stale == null
          ? null
          : RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(RadiusTokens.md),
              side: BorderSide(color: context.colors.warning, width: 2),
            ),
      child: Padding(padding: const EdgeInsetsDirectional.all(SpaceTokens.s4), child: body),
    );
  }
}

/// A choice button that says when it is the one chosen, in words to a screen reader and with a
/// tick on screen — never by colour alone.
class ChoiceButton extends StatelessWidget {
  const ChoiceButton({
    required this.label,
    required this.chosen,
    this.onPressed,
    this.hint,
    super.key,
  });

  final String label;
  final bool chosen;
  final VoidCallback? onPressed;

  /// The card's note, read with the button as the web ties it with `aria-describedby`.
  final String? hint;

  @override
  Widget build(BuildContext context) => Semantics(
    selected: chosen,
    hint: hint,
    child: chosen
        ? FilledButton.icon(
            onPressed: onPressed,
            icon: const BoIcon(BoIcons.check, size: SizeTokens.chipIcon),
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
                  if (tag != null) _tagChip(tag!),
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

/// A row's label (*Your rule*, *One-time*) under its title, as the shared chip.
Widget _tagChip(String label) => Padding(
  padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
  child: Align(
    alignment: AlignmentDirectional.centerStart,
    child: StatusChip(tone: ChipTone.brand, label: label),
  ),
);

/// A step's number in a circle, or a tick on the positive colour once it is answered.
class StepMark extends StatelessWidget {
  const StepMark({required this.number, required this.done, this.current = false, super.key});

  final int number;
  final bool done;

  /// The stepper's pill on screen: the brand's colours.
  final bool current;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final style = Theme.of(context).textTheme.labelMedium;
    return ExcludeSemantics(
      child: Container(
        width: SpaceTokens.s8,
        height: SpaceTokens.s8,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: done ? c.positive : (current ? c.onBrand : c.surface),
          shape: BoxShape.circle,
        ),
        child: done
            ? BoIcon(BoIcons.check, size: SizeTokens.chipIcon, color: c.onBrand)
            : Text(
                CheckInWords(context).count(number),
                style: style?.copyWith(color: current ? c.brand : c.ink),
              ),
      ),
    );
  }
}

/// A bill row: the date block, the name, its status and amount.
class _BillRow extends StatelessWidget {
  const _BillRow({required this.line, required this.oneTime, required this.words});

  final OccurrenceLine line;
  final bool oneTime;
  final CheckInWords words;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final when = DateTime.utc(line.dueDate.year, line.dueDate.month, line.dueDate.day);
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: Row(
        children: [
          ExcludeSemantics(
            child: Container(
              constraints: const BoxConstraints(minWidth: SizeTokens.avatarMd),
              padding: const EdgeInsetsDirectional.all(SpaceTokens.s1),
              decoration: BoxDecoration(
                color: c.surfaceSunk,
                borderRadius: BorderRadius.circular(RadiusTokens.sm),
              ),
              child: Column(
                children: [
                  Text(DateFormat.d(words.locale).format(when), style: text.titleSmall),
                  Text(
                    DateFormat.MMM(words.locale).format(when),
                    style: text.labelSmall?.copyWith(color: c.ink3),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(width: SpaceTokens.s3),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(line.billName, style: text.titleMedium),
                if (oneTime) _tagChip(l.bills_kind_ONE_TIME),
                Text(
                  words.occurrence(line),
                  style: text.bodySmall?.copyWith(
                    color: line.overdue ? context.palette.needsCategory : c.ink2,
                  ),
                ),
                if (line.payAtUrl != null) PayLink(url: line.payAtUrl, host: line.payAtHost),
              ],
            ),
          ),
          const SizedBox(width: SpaceTokens.s2),
          Amount(line.amount),
        ],
      ),
    );
  }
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
      style: Theme.of(context).textTheme.labelMedium?.copyWith(color: context.colors.ink2),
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
      style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: context.colors.ink2),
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
        Icon(Icons.error_outline, size: 18, color: context.colors.negative),
        const SizedBox(width: SpaceTokens.s1),
        Expanded(
          child: Text(
            text,
            style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: context.colors.negative),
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
