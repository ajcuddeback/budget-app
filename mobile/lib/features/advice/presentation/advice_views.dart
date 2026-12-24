import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/help_toggle.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/presentation/card_screen.dart';
import 'package:budget_owl/features/advice/data/advice_repository.dart';
import 'package:budget_owl/features/advice/domain/advice.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Over by and tips on the phone (money-flow.md, "Over by", "Tips"; #30, #31): the same sentences
/// as the web's, from the same `en.json` keys, and the same rules: a figure that moves no money says
/// so, and a tip never moves money — **Pay** opens the card's Pay from, where the person chooses.

/// **Over by, named by account**: where the month's shortfall came from.
class OverByLines extends StatelessWidget {
  const OverByLines({required this.overBy, super.key});

  final OverBy overBy;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final over = overBy;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final line in over.accounts) _OverByLine(line: line),
        if (over.notFromAnAccount.amount > Decimal.zero)
          _Bullet(l.advice_overBy_noAccount(context.money(over.notFromAnAccount))),
        if (over.planned.amount > Decimal.zero)
          _Bullet(l.advice_overBy_planned(context.money(over.planned))),
        CardNote(l.advice_overBy_note),
        HelpToggle(text: l.advice_overBy_help, label: l.common_helpToggle),
      ],
    );
  }
}

class _OverByLine extends StatelessWidget {
  const _OverByLine({required this.line});

  final OverByLine line;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final amount = context.money(line.amount);
    final due = line.dueDate;
    final cover = line.coverFrom;
    final owed = line.owed;
    return _Bullet(
      line.isCard
          ? due == null
                ? l.advice_overBy_card(amount, line.accountName)
                : l.advice_overBy_cardDue(amount, line.accountName, context.date(due))
          : l.advice_overBy_bank(amount, line.accountName),
      detail: line.flagged && due != null && owed != null
          ? l.advice_overBy_cardShort(context.date(due), context.money(owed))
          : cover == null
          ? null
          : l.advice_overBy_coverFrom(cover.accountName, context.money(cover.balance)),
      flag: line.flagged,
    );
  }
}

/// One sentence of a list, and a quieter one under it. A flag is bold in the accent text colour,
/// so it does not rely on colour alone.
class _Bullet extends StatelessWidget {
  const _Bullet(this.text, {this.detail, this.flag = false});

  final String text;
  final String? detail;
  final bool flag;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context).textTheme;
    final c = context.colors;
    final under = detail;
    return Padding(
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Sentence(text),
          if (under != null)
            Sentence(
              under,
              style: flag
                  ? theme.bodyMedium?.copyWith(color: c.accentText, fontWeight: FontWeight.w600)
                  : theme.bodySmall?.copyWith(color: c.muted),
            ),
        ],
      ),
    );
  }
}

/// The tips, each with its arithmetic, Pay and Dismiss.
class TipsList extends StatelessWidget {
  const TipsList({
    required this.tips,
    required this.canWrite,
    required this.canDismiss,
    required this.onPay,
    required this.onDismiss,
    this.busyKey,
    super.key,
  });

  final List<Tip> tips;

  /// May this person pay a card? A `VIEWER` may not, so Pay is not offered.
  final bool canWrite;

  /// Home writes nothing, so it shows tips without Dismiss.
  final bool canDismiss;
  final String? busyKey;
  final void Function(Tip tip) onPay;
  final void Function(String key) onDismiss;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final (index, tip) in tips.indexed) ...[
          if (index > 0) const Divider(height: SpaceTokens.s6),
          _TipTile(
            tip: tip,
            canPay: canWrite,
            canDismiss: canDismiss,
            busy: busyKey != null,
            onPay: () => onPay(tip),
            onDismiss: () => onDismiss(tip.key),
          ),
        ],
        CardNote(l.advice_tips_note),
        HelpToggle(text: l.advice_tips_help, label: l.common_helpToggle),
      ],
    );
  }
}

class _TipTile extends StatelessWidget {
  const _TipTile({
    required this.tip,
    required this.canPay,
    required this.canDismiss,
    required this.busy,
    required this.onPay,
    required this.onDismiss,
  });

  final Tip tip;
  final bool canPay;
  final bool canDismiss;
  final bool busy;
  final VoidCallback onPay;
  final VoidCallback onDismiss;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final theme = Theme.of(context).textTheme;
    String money(Money? value) => value == null ? '' : context.money(value);
    final due = tip.dueDate;
    final date = due == null ? '' : context.date(due);
    final card = tip.accountName ?? '';
    final lead = switch (tip.kind) {
      TipKind.payCardToAvoidInterest => l.advice_tips_payCard(
        card,
        money(tip.amount),
        tip.fromAccountName ?? '',
        date,
        money(tip.interest),
      ),
      TipKind.cardSpendingPastLeft => l.advice_tips_cardSpending(
        money(tip.amount),
        money(tip.left),
      ),
    };
    final math = switch (tip.kind) {
      TipKind.payCardToAvoidInterest => [
        l.advice_tips_payCardMath(
          money(tip.amount),
          tip.apr == null ? '' : Decimal.parse(tip.apr!).toString(),
          '${tip.days ?? 0}',
          money(tip.interest),
        ),
        [
          l.advice_tips_runwayHas(tip.fromAccountName ?? '', money(tip.fromBalance)),
          l.advice_tips_runwayBefore(date, money(tip.billsBefore), money(tip.incomeBefore)),
        ].join(' '),
        l.advice_tips_runwayLowest(money(tip.lowestBalance)),
      ],
      TipKind.cardSpendingPastLeft => [
        for (final share in tip.cards)
          l.advice_tips_cardSpendingShare(share.accountName, context.money(share.amount)),
      ],
    };
    final muted = theme.bodySmall?.copyWith(color: context.colors.muted);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Sentence(lead, style: theme.bodyMedium?.copyWith(fontWeight: FontWeight.w600)),
        const SizedBox(height: SpaceTokens.s1),
        for (final step in math) Sentence(step, style: muted),
        const SizedBox(height: SpaceTokens.s2),
        Wrap(
          spacing: SpaceTokens.s2,
          runSpacing: SpaceTokens.s2,
          children: [
            if (canPay && tip.kind == TipKind.payCardToAvoidInterest && tip.accountId != null)
              FilledButton(
                onPressed: busy ? null : onPay,
                child: Text(l.advice_tips_payButton(card)),
              ),
            if (canDismiss)
              Semantics(
                label: l.advice_tips_dismissLabel,
                button: true,
                excludeSemantics: true,
                child: TextButton(
                  onPressed: busy ? null : onDismiss,
                  child: Text(l.advice_tips_dismiss),
                ),
              ),
          ],
        ),
      ],
    );
  }
}

/// A month's Over by and tips, for the Budget tab and Home. Nothing while it loads or when it
/// cannot be read — a server a release behind included: the screen never depends on it.
class MonthAdvice extends ConsumerStatefulWidget {
  const MonthAdvice({
    required this.period,
    required this.canWrite,
    required this.dismissible,
    super.key,
  });

  final YearMonth period;
  final bool canWrite;

  /// Bills & income dismisses; Home, which writes nothing, does not.
  final bool dismissible;

  @override
  ConsumerState<MonthAdvice> createState() => _MonthAdviceState();
}

class _MonthAdviceState extends ConsumerState<MonthAdvice> {
  String? _busy;
  AppError? _error;
  String? _notice;

  Future<void> _dismiss(String key) async {
    final said = context.l10n.advice_tips_dismissed;
    setState(() {
      _busy = key;
      _error = null;
      _notice = null;
    });
    try {
      await ref.read(adviceWriterProvider).dismiss(key);
      if (mounted) setState(() => _notice = said);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final advice = ref.watch(adviceProvider(widget.period)).data;
    if (advice == null) return const SizedBox.shrink();
    final over = advice.overBy;
    final error = _error;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (over != null)
          PlanCard(
            title: l.advice_overBy_heading(context.money(over.amount)),
            children: [OverByLines(overBy: over)],
          ),
        if (advice.tips.isNotEmpty || _notice != null)
          PlanCard(
            title: l.advice_tips_heading,
            children: [
              if (_notice != null) NoticeBanner(text: _notice!, success: true),
              if (error != null) NoticeBanner(text: context.errorMessage(error)),
              if (advice.tips.isNotEmpty)
                TipsList(
                  tips: advice.tips,
                  canWrite: widget.canWrite,
                  canDismiss: widget.dismissible && widget.canWrite,
                  busyKey: _busy,
                  onPay: (tip) =>
                      unawaited(openCard(context, tip.accountId!, payFrom: tip.fromAccountId)),
                  onDismiss: (key) => unawaited(_dismiss(key)),
                ),
            ],
          ),
      ],
    );
  }
}

/// A card's own share of Over by and its tips, on its page: a section of its own.
class CardAdvice extends ConsumerStatefulWidget {
  const CardAdvice({
    required this.cardId,
    required this.period,
    required this.canWrite,
    required this.onPay,
    super.key,
  });

  final String cardId;
  final YearMonth period;
  final bool canWrite;

  /// Opens the page's own Pay from, as the tip suggests.
  final void Function(Tip tip) onPay;

  @override
  ConsumerState<CardAdvice> createState() => _CardAdviceState();
}

class _CardAdviceState extends ConsumerState<CardAdvice> {
  String? _busy;
  AppError? _error;
  String? _notice;

  Future<void> _dismiss(String key) async {
    final said = context.l10n.advice_tips_dismissed;
    setState(() {
      _busy = key;
      _error = null;
      _notice = null;
    });
    try {
      await ref.read(adviceWriterProvider).dismiss(key);
      if (mounted) setState(() => _notice = said);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final advice = ref.watch(adviceProvider(widget.period)).data;
    if (advice == null) return const SizedBox.shrink();
    final line = advice.lineFor(widget.cardId);
    final tips = [
      for (final tip in advice.tips)
        if (tip.concerns(widget.cardId)) tip,
    ];
    if (line == null && tips.isEmpty && _notice == null) return const SizedBox.shrink();
    final error = _error;
    return PlanCard(
      title: l.advice_tips_heading,
      children: [
        if (_notice != null) NoticeBanner(text: _notice!, success: true),
        if (error != null) NoticeBanner(text: context.errorMessage(error)),
        if (line != null) ...[_OverByLine(line: line), CardNote(l.advice_overBy_note)],
        if (tips.isNotEmpty)
          TipsList(
            tips: tips,
            canWrite: widget.canWrite,
            canDismiss: widget.canWrite,
            busyKey: _busy,
            onPay: widget.onPay,
            onDismiss: (key) => unawaited(_dismiss(key)),
          ),
      ],
    );
  }
}
