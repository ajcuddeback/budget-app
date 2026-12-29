import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/accounts/presentation/pay_a_card_sheet.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bank/presentation/bank_questions.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/bill_questions.dart';
import 'package:budget_owl/features/bills/presentation/paycheck_sheet.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/check_in/data/check_in_repository.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/check_in/domain/requests.dart';
import 'package:budget_owl/features/check_in/presentation/check_in_sheets.dart';
import 'package:budget_owl/features/check_in/presentation/check_in_steps.dart';
import 'package:budget_owl/features/check_in/presentation/check_in_text.dart';
import 'package:budget_owl/features/check_in/presentation/paid_sheet.dart';
import 'package:budget_owl/features/goals/data/goals_repository.dart';
import 'package:budget_owl/features/goals/domain/goal.dart';
import 'package:budget_owl/shared/debt_box.dart';
import 'package:budget_owl/shared/widgets/mascot_note.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart' show openSheet;
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// The weekly check-in tab (weekly-check-in.md): one step per screen, as the mobile artboards
/// draw it, over the week the server says is current.
///
/// - **Every answer is saved as it is given**, one request each, and the week is read again, so
///   every figure shown is the server's. Back and forward never lose an answer.
/// - **A stale refusal re-reads and marks each item with its reason**, opening the first one's
///   step. Nothing still valid is cleared.
/// - **A `VIEWER` sees every step, item, answer and figure and no control.** The server refuses
///   the writes regardless; a forced one shows the translated `403`.
/// - **Offline, every control is disabled** with the offline note, and nothing is queued.
class CheckInScreen extends ConsumerStatefulWidget {
  const CheckInScreen({super.key});

  @override
  ConsumerState<CheckInScreen> createState() => _CheckInScreenState();
}

class _CheckInScreenState extends ConsumerState<CheckInScreen> implements CheckInActions {
  /// Another week's draft, opened from `409 check-in-draft-open`; null is the current week.
  String? _requested;

  /// Which shown step is on screen.
  int _screen = 0;
  bool _busy = false;
  AppError? _actionError;
  String? _notice;

  /// A refusal of an answer that needs words of the check-in's own (the code is shared with linking).
  String? _answerRefusal;
  List<StaleItem> _stale = const [];

  /// Another week's unfinished draft, from `409 check-in-draft-open`.
  String? _draftOpen;

  /// The debt-plan prompt's tick, per item, before the answer it belongs to is given.
  final Map<String, bool> _prompts = {};

  final GlobalKey _topKey = GlobalKey();
  final GlobalKey _stepperKey = GlobalKey();

  /// *Remember these shops next time*, once flipped here; until then read from the answers.
  bool? _rememberChoice;

  Snapshot<Week> get _snapshot => ref.read(checkInProvider(_requested));

  Week? get _week => _snapshot.data;

  bool get _canWrite => ref.read(signedInProvider)?.membership?.role.canWrite ?? false;

  bool get _online => ref.read(reachabilityProvider).canWrite;

  @override
  bool get editable => _canWrite && _week?.status == CheckInStatus.draft;

  @override
  bool get enabled => editable && _online && !_busy;

  Future<void> _reread() => ref.read(checkInProvider(_requested).notifier).refresh();

  /// One write at a time; every refusal is read for what it means.
  Future<void> _run(Future<void> Function() write, {bool reread = true}) async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _actionError = null;
      _answerRefusal = null;
      _notice = null;
    });
    try {
      await write();
      if (reread) await _reread();
    } on AppError catch (error) {
      await _refused(error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// A refusal a re-read answers: someone else answered first, finished the week, or the draft
  /// moved. Anything else is shown as it came.
  Future<void> _refused(AppError error) async {
    final l = context.l10n;
    switch (error.code) {
      case 'stale-version':
        setState(() => _notice = l.checkIn_answerConflict);
        await _reread();
      case 'check-in-completed' || 'not-found':
        setState(() => _actionError = error);
        await _reread();
      case 'check-in-stale':
        setState(() => _stale = staleItems(error.params));
        await _reread();
        _showFirstStale();
      case 'transaction-already-planned':
        // Another answer this week names that charge. Linking's own sentence would say "unlink it".
        setState(() => _answerRefusal = l.error_transaction_already_planned_check_in);
      case 'check-in-draft-open':
        final open = error.params['week'];
        if (open is String && weekPattern.hasMatch(open)) {
          setState(() => _draftOpen = open);
        } else {
          setState(() => _actionError = error);
        }
      default:
        setState(() => _actionError = error);
    }
  }

  void _showFirstStale() {
    final week = _week;
    if (week == null || !mounted) return;
    String? first;
    for (final item in _stale) {
      if (item.itemKey != null) {
        first = item.itemKey;
        break;
      }
    }
    final index = first == null
        ? week.steps.length - 1
        : week.steps.indexWhere((s) => s.items.any((i) => i.itemKey == first));
    setState(() => _screen = index < 0 ? 0 : index);
    _reveal(_topKey);
  }

  void _forget(String itemKey) {
    _stale = [
      for (final item in _stale)
        if (item.itemKey != itemKey) item,
    ];
  }

  // ------------------------------------------------------------------------------- actions

  @override
  String? staleFor(Item item) {
    for (final stale in _stale) {
      if (stale.itemKey == item.itemKey) return CheckInWords(context).stale(stale.reason);
    }
    return null;
  }

  @override
  bool prompted(Item item) =>
      _prompts[item.itemKey] ??
      item.answer?.recordDebtPayment ??
      // Ticked for a debt's bill unless a payment is already logged that month, as Bills (#176).
      debtBoxTicked(offered: item.debtPromptName != null, loggedThisMonth: item.debtLogged);

  @override
  void answer(Item item, Body body) {
    final week = _week;
    if (week == null || !enabled) return;
    unawaited(
      _run(() async {
        await ref.read(checkInWriterProvider).answer(week.week, item, body);
        _forget(item.itemKey);
      }),
    );
  }

  @override
  void togglePrompt(Item item, {required bool value}) {
    setState(() => _prompts[item.itemKey] = value);
    final given = item.answer;
    if (given?.choice == AnswerChoice.markPaid) {
      // Replacing the answer must not forget how it was said to be paid.
      answer(
        item,
        markPaid(
          recordDebtPayment: value,
          paidFromAccountId: given?.paidFromAccountId,
          transactionId: given?.transactionId,
        ),
      );
    } else if (given?.choice == AnswerChoice.attach &&
        given?.billId != null &&
        given?.dueDate != null) {
      answer(
        item,
        attach(
          billId: given!.billId!,
          dueDate: given.dueDate!,
          remember: given.remember,
          recordDebtPayment: value,
        ),
      );
    }
  }

  @override
  Future<void> pickCategory(Item item) async {
    final week = _week;
    if (week == null || !enabled) return;
    final categories = ref.read(categoriesProvider).data ?? const <Category>[];
    final pick = await showCategorySheet(context, item: item, categories: categories);
    if (pick == null || !mounted) return;
    if (pick.clear) {
      if (item.answer == null) return;
      await _run(() async {
        await ref.read(checkInWriterProvider).clear(week.week, item);
        _forget(item.itemKey);
      });
      return;
    }
    chooseCategory(item, pick.categoryId!);
  }

  @override
  void chooseCategory(Item item, String categoryId) =>
      answer(item, category(categoryId, remember: item.payeeName != null && rememberShops));

  /// Step 2's rows filed with a category, whose shop can be remembered.
  List<Item> get _filed => [
    for (final item in _week?.stepNamed(StepName.categorize)?.items ?? const <Item>[])
      if (item.payeeName != null && item.answer?.choice == AnswerChoice.category) item,
  ];

  @override
  bool get rememberShops {
    final chosen = _rememberChoice;
    if (chosen != null) return chosen;
    final filed = _filed;
    return filed.isNotEmpty && filed.every((item) => item.answer!.remember);
  }

  /// One answer per row filed so far, each from the week the last one returned.
  @override
  void setRememberShops({required bool value}) {
    final week = _week;
    if (week == null || !enabled) return;
    setState(() => _rememberChoice = value);
    final keys = [
      for (final item in _filed)
        if (item.answer!.remember != value) item.itemKey,
    ];
    unawaited(
      _run(() async {
        for (final key in keys) {
          // Each answer is replaced at the version the last write left it.
          if (key != keys.first) await _reread();
          final item = _filed.where((i) => i.itemKey == key).firstOrNull;
          final chosen = item?.chosenCategoryId;
          if (item == null || chosen == null) continue;
          await ref
              .read(checkInWriterProvider)
              .answer(week.week, item, category(chosen, remember: value));
          _forget(key);
        }
      }),
    );
  }

  @override
  Future<void> chooseHowPaid(Item item) async {
    if (!enabled) return;
    final pick = await showPaidSheet(context, item: item);
    if (pick == null || !mounted) return;
    answer(
      item,
      markPaid(
        recordDebtPayment: prompted(item),
        paidFromAccountId: pick.accountId,
        transactionId: pick.transactionId,
      ),
    );
  }

  @override
  String? accountName(String id) {
    for (final account in ref.read(accountsProvider).data ?? const <Account>[]) {
      if (account.id == id) return account.label;
    }
    return null;
  }

  @override
  Future<void> pickBill(Item item) async {
    final choices = _week?.stepNamed(StepName.bills)?.billChoices ?? const <BillChoice>[];
    if (!enabled || choices.isEmpty) return;
    final pick = await showBillSheet(context, item: item, choices: choices);
    if (pick == null || !mounted) return;
    answer(
      item,
      attach(
        billId: pick.billId,
        dueDate: pick.dueDate,
        remember: pick.remember,
        // The prompt belongs to the bill the server named; a different bill carries none.
        recordDebtPayment: pick.billId == item.billId && prompted(item),
      ),
    );
  }

  /// Bills & Income's sheet, opened on the plan figure. It writes at once, outside the draft, and
  /// the week is read again for the figures it moves.
  @override
  bool get canPayCards => _canWrite && _online && !_busy;

  final Set<String> _notYet = {};

  @override
  Set<String> get notYet => _notYet;

  @override
  void dismissCard(CardDue due) => setState(() => _notYet.add(due.accountId));

  /// **Pay it now**: the Pay a card sheet on that card. Paying is not an answer, so it writes at
  /// once, outside the draft; the week is read again so the card drops out of the question and a
  /// bill it paid out of what is still to pay.
  @override
  Future<void> payCard(CardDue due) async {
    if (!canPayCards) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await showPayACardSheet(context, cardId: due.accountId);
    if (said == null || !mounted) return;
    setState(() => _notice = said);
    await _reread();
  }

  @override
  Future<void> receive(IncomeLine line) async {
    final planned = line.expectedWire;
    if (!enabled || planned == null) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    // The source's own account, not the matched hint's; unreadable means no deposit is offered.
    final source = await readIncomeSource(
      ref.read(apiClientProvider),
      line.incomeSourceId,
      YearMonth.of(line.expectedDate),
    );
    if (!mounted) return;
    final said = await openSheet(
      context,
      ReceivePaycheckSheet(
        accountName: source?.accountName,
        accountId: source?.accountId,
        name: line.name,
        currency: line.expected.currency,
        paycheck: Paycheck(
          incomeSourceId: line.incomeSourceId,
          payDate: line.expectedDate,
          plannedAmount: planned,
          received: false,
        ),
      ),
    );
    if (said == null || !mounted) return;
    setState(() => _notice = said);
    await _reread();
  }

  @override
  void allocate(Choice choice) {
    final step = _week?.stepNamed(StepName.nextWeek);
    final item = step?.allocation;
    final surplus = step?.figures?.surplusWire;
    if (item == null || surplus == null) return;
    // The server's own surplus, sent back so it can tell the person saw the same figure.
    // Exactly one open account in the surplus's currency is the obvious source: preselected (#88).
    final sources = surplusAccounts(choice);
    final body = allocation(
      choice,
      surplus,
      accountId: sources.length == 1 ? sources.single.id : null,
    );
    if (body != null) answer(item, body);
  }

  @override
  void allocateFrom(Choice choice, String accountId) {
    final step = _week?.stepNamed(StepName.nextWeek);
    final item = step?.allocation;
    final surplus = step?.figures?.surplusWire;
    if (item == null || surplus == null) return;
    // The same answer again, with the account (or without it), replacing the one given.
    final body = allocation(choice, surplus, accountId: accountId);
    if (body != null) answer(item, body);
  }

  @override
  List<Account> surplusAccounts(Choice choice) {
    if (choice.choice != AnswerChoice.debt && choice.choice != AnswerChoice.goal) return const [];
    final currency = _week?.stepNamed(StepName.nextWeek)?.figures?.surplus?.currency;
    if (currency == null) return const [];
    if (choice.choice == AnswerChoice.goal) {
      // A goal kept in no account refuses an account (`400`): offered only when it is known to
      // be kept in one, so a list still loading offers nothing rather than a wrong thing.
      final goals = ref.read(goalsProvider).data?.content ?? const <Goal>[];
      final goal = goals.where((g) => g.id == choice.goalId).firstOrNull;
      if (goal?.accountId == null) return const [];
    }
    return payableAccounts(ref.read(accountsProvider).data ?? const <Account>[], currency);
  }

  @override
  void finish() {
    final week = _week;
    if (week == null || !enabled || week.version == null || week.basis == null) return;
    unawaited(
      _run(() async {
        await ref.read(checkInWriterProvider).complete(week);
        if (mounted) {
          setState(() {
            _stale = const [];
            _screen = 0;
          });
        }
      }),
    );
  }

  @override
  Future<void> discard() async {
    final week = _week;
    if (week == null || !enabled) return;
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.checkIn_discardTitle,
      message: l.checkIn_discardMessage,
      action: l.checkIn_discard,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    await _run(() async {
      await ref.read(checkInWriterProvider).discard(week.week);
      if (mounted) {
        setState(() {
          _notice = l.checkIn_discarded;
          _stale = const [];
          _screen = 0;
        });
      }
    });
    // _run cleared the notice before the write; say what happened once it is done.
    if (mounted && _actionError == null) setState(() => _notice = l.checkIn_discarded);
  }

  void _start() {
    final week = _week;
    if (week == null || !_canWrite || !_online) return;
    unawaited(_run(() => ref.read(checkInWriterProvider).start(week.week)));
  }

  /// Discards the other week's draft that blocks this one; the person then starts this one.
  Future<void> _discardOpenDraft() async {
    final open = _draftOpen;
    if (open == null || !_canWrite) return;
    final l = context.l10n;
    await _run(() async {
      await ref.read(checkInWriterProvider).discard(open);
      if (mounted) setState(() => _draftOpen = null);
    });
    if (mounted && _actionError == null) setState(() => _notice = l.checkIn_discarded);
  }

  void _openWeek(String? week) => setState(() {
    _requested = week;
    _rememberChoice = null;
    _draftOpen = null;
    _stale = const [];
    _notice = null;
    _actionError = null;
    _screen = 0;
  });

  @override
  void open(String route) => context.go(route);

  void _go(int index, int shown) {
    setState(() => _screen = index.clamp(0, shown == 0 ? 0 : shown - 1));
    _reveal(_stepperKey);
  }

  /// Brings [key]'s widget to the top once the new step is laid out: a step opens at its start,
  /// as the web's scrolls to the top, never half-way down the one before.
  void _reveal(GlobalKey key) {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final target = key.currentContext;
      if (target != null && target.mounted) {
        Scrollable.ensureVisible(target);
      }
    });
  }

  // --------------------------------------------------------------------------------- build

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    // Watched so a change of role, connection or categories rebuilds what is offered.
    ref
      ..watch(signedInProvider)
      ..watch(reachabilityProvider)
      ..watch(categoriesProvider)
      // The surplus's "From" is offered from these; the goals say which are kept in no account.
      ..watch(accountsProvider)
      ..watch(goalsProvider);
    final snapshot = ref.watch(checkInProvider(_requested));
    // Stays true once seen, so the last answer's notice is still drawn.
    // Bill questions (#163) and the matcher's (ADR-0082) share the one Needs you list.
    final asked =
        (ref.watch(bankQuestionsProvider).data?.content.isNotEmpty ?? false) ||
        (ref.watch(bankPairsProvider).data?.needsYou ?? 0) > 0 ||
        (ref.watch(billMatchesProvider).data?.waiting ?? 0) > 0;
    _bankQuestions = _bankQuestions || asked;
    final week = snapshot.data;
    _oneTime = week == null ? const {} : _oneTimeIds(week);
    return Screen(
      title: switch (week?.status) {
        null => l.title_checkIn,
        CheckInStatus.completed => l.checkIn_doneForWeek(CheckInWords(context).count(week!.number)),
        _ => l.checkIn_title,
      },
      onRefresh: _reread,
      body: SnapshotView<Week>(snapshot: snapshot, onRetry: _reread, builder: _body),
    );
  }

  /// The ids of one-time bills and income sources among the week's lines (#104). The week's lines
  /// carry no schedule, so it is read from the Budget page's own cached month lists, for each month
  /// a line falls in (one, or two across a month end). A list that has not loaded, or failed, adds
  /// nothing: the tag is left out, never guessed.
  Set<String> _oneTimeIds(Week week) {
    final months = <YearMonth>{YearMonth.of(week.weekStart)};
    for (final step in week.steps) {
      for (final line in step.income ?? const <IncomeLine>[]) {
        months.add(YearMonth.of(line.expectedDate));
      }
      for (final line in step.bills ?? const <OccurrenceLine>[]) {
        months.add(YearMonth.of(line.dueDate));
      }
      for (final item in step.items) {
        if (item.dueDate != null) months.add(YearMonth.of(item.dueDate!));
      }
    }
    return {
      for (final month in months) ...[
        for (final bill
            in ref.watch(billsProvider(BillsQuery(month))).data?.content ?? const <Bill>[])
          if (bill.schedule.kind == ScheduleKind.oneTime) bill.id,
        for (final source
            in ref.watch(incomeProvider(month)).data?.content ?? const <IncomeSource>[])
          if (source.schedule.kind == ScheduleKind.oneTime) source.id,
      ],
    };
  }

  Set<String> _oneTime = const {};
  bool _bankQuestions = false;

  Widget _body(BuildContext context, Week week, Widget? stale) {
    final l = context.l10n;
    final words = CheckInWords(context);
    final text = Theme.of(context).textTheme;
    final steps = week.steps;
    final screen = _screen.clamp(0, steps.isEmpty ? 0 : steps.length - 1);
    final nothingNew =
        week.status != CheckInStatus.completed &&
        steps.every((s) => s.questions == 0) &&
        !_bankQuestions;
    final general = {
      for (final item in _stale)
        if (item.itemKey == null) item.reason,
    };
    final soFar = week.stepNamed(StepName.nextWeek)?.figures?.soFar ?? false;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (_requested != null)
          Gutter(
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton.icon(
                onPressed: () => _openWeek(null),
                icon: const Icon(Icons.arrow_back),
                label: Text(l.checkIn_backToCurrent),
              ),
            ),
          ),
        ?(stale == null ? null : Gutter(child: stale)),
        KeyedSubtree(
          key: _topKey,
          child: Gutter(
            child: Text(
              words.eyebrow(week),
              style: text.bodySmall?.copyWith(color: context.colors.ink3),
            ),
          ),
        ),
        if (week.status != CheckInStatus.completed) Lede(l.checkIn_savedAsYouGo),
        if (_actionError != null)
          Gutter(
            child: NoticeBanner(
              text: _actionError!.isConnectivity
                  ? writesOffText(l, ref.read(reachabilityProvider))
                  : context.errorMessage(_actionError!),
              icon: Icons.error_outline,
            ),
          ),
        if (_answerRefusal != null) Gutter(child: NoticeBanner(text: _answerRefusal!)),
        if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
        if (_draftOpen != null) Gutter(child: _draftOpenBanner(context, _draftOpen!)),
        if (_stale.isNotEmpty)
          Gutter(
            child: NoticeBanner(
              icon: Icons.error_outline,
              text: [l.checkIn_staleIntro, for (final r in general) words.stale(r)].join('\n'),
            ),
          ),
        // The server shows "What's new" only for its own questions, so with none of those the
        // bank's are asked here, on the first screen and after the week is finished.
        if (_bankQuestions &&
            (week.status == CheckInStatus.completed ||
                (screen == 0 && week.stepNamed(StepName.whatsNew) == null))) ...[
          const BankQuestionsSection(),
          const BankPairInboxSection(),
          const BillQuestionsSection(),
        ],
        if (week.otherCurrencyRows > 0)
          Lede(l.checkIn_otherCurrencies(words.count(week.otherCurrencyRows))),
        if (week.status == CheckInStatus.completed)
          _completed(context, week, words)
        else ...[
          if (week.status == CheckInStatus.notStarted)
            _notStarted(context)
          else if (!_canWrite)
            Lede(l.checkIn_readOnly),
          // Why the controls are off — unless the stale label above already says "offline"
          // (one banner, not two: phase 1's G2).
          if (editable && !_online && stale == null) const Gutter(child: OfflineNote()),
          if (steps.isNotEmpty) ...[
            _Stepper(
              key: _stepperKey,
              steps: steps,
              current: screen,
              onPick: (index) => _go(index, steps.length),
            ),
            if (nothingNew)
              Gutter(
                child: MascotNote(
                  title: l.checkIn_nothingNew,
                  mood: MascotMood.sleepy,
                  tone: MascotNoteTone.brand,
                ),
              ),
            StepSection(
              key: ValueKey(steps[screen].step),
              step: steps[screen],
              number: screen + 1,
              soFar: soFar,
              billChoices: week.stepNamed(StepName.bills)?.billChoices ?? const [],
              oneTime: _oneTime,
              bankQuestions: _bankQuestions,
              billQuestions: ref.watch(billMatchesProvider).data?.waiting ?? 0,
              surplus: week.stepNamed(StepName.nextWeek)?.figures,
              mascot: !nothingNew,
              progress: l.checkIn_progress(
                words.count(week.answeredSteps),
                words.count(steps.length),
              ),
              actions: this,
            ),
            _footer(context, words, steps, screen),
          ],
        ],
      ],
    );
  }

  Widget _draftOpenBanner(BuildContext context, String open) {
    final l = context.l10n;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        NoticeBanner(text: l.checkIn_draftOpen(open), icon: Icons.info_outline),
        Wrap(
          spacing: SpaceTokens.s2,
          children: [
            TextButton(onPressed: () => _openWeek(open), child: Text(l.checkIn_draftOpenOpen)),
            TextButton(
              onPressed: _busy || !_online ? null : _discardOpenDraft,
              child: Text(l.checkIn_draftOpenDiscard),
            ),
          ],
        ),
      ],
    );
  }

  Widget _notStarted(BuildContext context) {
    final l = context.l10n;
    return Gutter(
      child: Card(
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Semantics(
                header: true,
                child: Text(l.checkIn_notStarted, style: Theme.of(context).textTheme.titleLarge),
              ),
              const SizedBox(height: SpaceTokens.s2),
              if (_canWrite) ...[
                Text(l.checkIn_notStartedBody),
                const SizedBox(height: SpaceTokens.s3),
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: FilledButton(
                    onPressed: _busy || !_online ? null : _start,
                    child: Text(l.checkIn_start),
                  ),
                ),
                const OfflineNote(),
              ] else
                Text(l.checkIn_notStartedReadOnly),
            ],
          ),
        ),
      ),
    );
  }

  Widget _completed(BuildContext context, Week week, CheckInWords words) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final by = week.completedBy?.name;
    final at = week.completedAt;
    return Gutter(
      child: Card(
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (at != null) Muted(l.checkIn_completedBy(by ?? '', words.instant(at))),
              Muted(l.checkIn_completedLede),
              const SizedBox(height: SpaceTokens.s2),
              // The sentence is the link: "Open" five times over says nothing to a screen reader.
              for (final line in words.summary(week))
                if (line.route == null)
                  Padding(
                    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
                    child: Text(line.text, style: text.bodyLarge),
                  )
                else
                  ListTile(
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(line.text),
                    trailing: const Icon(Icons.chevron_right),
                    onTap: () => open(line.route!),
                  ),
            ],
          ),
        ),
      ),
    );
  }

  /// Each screen ends by naming the next one, so the bar is never the only thing saying where
  /// you are.
  Widget _footer(BuildContext context, CheckInWords words, List<CheckInStep> steps, int screen) =>
      Padding(
        padding: const EdgeInsetsDirectional.fromSTEB(
          SpaceTokens.s4,
          SpaceTokens.s4,
          SpaceTokens.s4,
          SpaceTokens.s2,
        ),
        child: Wrap(
          alignment: WrapAlignment.spaceBetween,
          spacing: SpaceTokens.s2,
          runSpacing: SpaceTokens.s2,
          children: [
            if (screen > 0)
              OutlinedButton(
                onPressed: () => _go(screen - 1, steps.length),
                child: Text(context.l10n.checkIn_back),
              ),
            if (screen < steps.length - 1)
              FilledButton(
                onPressed: () => _go(screen + 1, steps.length),
                child: Text(words.nextStep(steps[screen + 1].step)),
              ),
          ],
        ),
      );
}

/// One pill per shown step, done ones ticked on the positive colour and the one on screen in the
/// brand's, then *"Step 2 of 4 · Categorize · 1 done"*. A pill opens its step.
class _Stepper extends StatelessWidget {
  const _Stepper({required this.steps, required this.current, required this.onPick, super.key});

  final List<CheckInStep> steps;
  final int current;
  final void Function(int index) onPick;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final words = CheckInWords(context);
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s4,
        SpaceTokens.s4,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: SpaceTokens.s2,
        children: [
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              for (var i = 0; i < steps.length; i++)
                Semantics(
                  button: true,
                  selected: i == current,
                  label: [
                    words.stepName(steps[i].step),
                    if (steps[i].answered) context.l10n.checkIn_stepDone,
                  ].join(', '),
                  excludeSemantics: true,
                  child: Material(
                    color: i == current
                        ? c.brand
                        : (steps[i].answered ? c.positiveSoft : c.surfaceSunk),
                    shape: const StadiumBorder(),
                    child: InkWell(
                      customBorder: const StadiumBorder(),
                      onTap: () => onPick(i),
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: SizeTokens.touch),
                        child: Padding(
                          padding: const EdgeInsetsDirectional.fromSTEB(
                            SpaceTokens.s1,
                            SpaceTokens.s1,
                            SpaceTokens.s3,
                            SpaceTokens.s1,
                          ),
                          child: Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              StepMark(
                                number: i + 1,
                                done: steps[i].answered,
                                current: i == current,
                              ),
                              const SizedBox(width: SpaceTokens.s2),
                              Text(
                                words.stepName(steps[i].step),
                                style: text.labelLarge?.copyWith(
                                  color: i == current ? c.onBrand : c.ink,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
            ],
          ),
          Text(words.stepper(steps, current), style: text.bodySmall?.copyWith(color: c.ink3)),
        ],
      ),
    );
  }
}
