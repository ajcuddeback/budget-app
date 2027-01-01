import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/routing/router.dart' show Routes;
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/tags/data/tags.dart';
import 'package:nightjar/features/transactions/data/plan_link_repository.dart' show isNoSuchRoute;
import 'package:nightjar/features/transactions/domain/requests.dart' show maxTagLength;
import 'package:nightjar/features/transactions/domain/transaction.dart' show LedgerQuery;
import 'package:nightjar/features/transactions/presentation/ledger_focus.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/grouped_row.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

enum _TagAction { rename, merge, delete }

/// The Categories page's **Tags** (transactions.md rule 21): each tag with how many transactions
/// carry it, and **Rename**, **Merge into…** and **Delete**. Every confirm says no money moves,
/// because none does. A rename onto a name another tag has offers to merge into it instead.
///
/// A `VIEWER` sees the list and no action; the API refuses one regardless. A server a release
/// behind has no tags, and the section is left out.
class TagsSection extends ConsumerStatefulWidget {
  const TagsSection({required this.canWrite, super.key});

  final bool canWrite;

  @override
  ConsumerState<TagsSection> createState() => _TagsSectionState();
}

class _TagsSectionState extends ConsumerState<TagsSection> {
  String? _notice;
  String? _error;

  Future<void> _run(Future<void> Function() action, String notice) async {
    setState(() {
      _notice = null;
      _error = null;
    });
    try {
      await action();
      if (mounted) setState(() => _notice = notice);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    }
  }

  Future<void> _actions(HouseholdTag tag, TagList all) async {
    final l = context.l10n;
    final choice = await showRowActions<_TagAction>(
      context,
      title: l.transactions_actionsFor(tag.name),
      online: ref.read(reachabilityProvider).canWrite,
      actions: [
        RowAction(_TagAction.rename, Icons.edit_outlined, l.tags_rename),
        RowAction(_TagAction.merge, Icons.merge_type, l.tags_merge),
        RowAction(_TagAction.delete, Icons.delete_outline, l.tags_deleteAction, danger: true),
      ],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case _TagAction.rename:
        await _rename(tag, all);
      case _TagAction.merge:
        final others = [
          for (final other in all.tags)
            if (other.id != tag.id) other,
        ];
        if (others.isEmpty) {
          setState(() {
            _notice = null;
            _error = l.tags_noOther;
          });
          return;
        }
        final into = await showDialog<HouseholdTag>(
          context: context,
          builder: (dialogContext) => SimpleDialog(
            title: Text(l.tags_mergeTitle(tag.name)),
            children: [
              for (final other in others)
                SimpleDialogOption(
                  onPressed: () => Navigator.of(dialogContext).pop(other),
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(minHeight: 48),
                    child: Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: Text(other.name),
                    ),
                  ),
                ),
            ],
          ),
        );
        if (into != null && mounted) await _merge(tag, into);
      case _TagAction.delete:
        final confirmed = await confirmAction(
          context,
          heading: l.tags_deleteHeading(tag.name),
          message: tag.transactionCount == 1
              ? l.tags_deleteMessageOne
              : l.tags_deleteMessage('${tag.transactionCount}'),
          action: l.tags_deleteAction,
          destructive: true,
        );
        if (confirmed) {
          await _run(() => ref.read(tagsWriterProvider).delete(tag), l.tags_deleted);
        }
    }
  }

  /// Asks first; a rename onto [into]'s name arrives here [instead], saying why it is offered.
  Future<void> _merge(HouseholdTag tag, HouseholdTag into, {bool instead = false}) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: instead ? l.error_tag_name_taken : l.tags_phone_mergeConfirm(tag.name, into.name),
      message: l.tags_mergeHint(tag.name),
      action: instead ? l.tags_mergeInstead(into.name) : l.tags_mergeAction,
    );
    if (confirmed) {
      await _run(() => ref.read(tagsWriterProvider).merge(tag, into), l.tags_merged);
    }
  }

  Future<void> _rename(HouseholdTag tag, TagList all) async {
    final l = context.l10n;
    final name = await showDialog<String>(
      context: context,
      builder: (_) => _RenameDialog(tag: tag),
    );
    if (name == null || name.trim().isEmpty || name.trim() == tag.name || !mounted) return;
    setState(() {
      _notice = null;
      _error = null;
    });
    try {
      await ref.read(tagsWriterProvider).rename(tag, name);
      if (mounted) setState(() => _notice = l.tags_renamed);
    } on AppError catch (error) {
      if (!mounted) return;
      // Another tag has the name: what the person wants is the two as one.
      final existing = all.named(name);
      if (error.code == 'tag-name-taken' && existing != null && existing.id != tag.id) {
        await _merge(tag, existing, instead: true);
        return;
      }
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      setState(() => _error = writeFailureText(context, ref, error));
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(tagsProvider);
    final failure = snapshot.error;
    // Nothing to list yet: still loading, offline with no copy (the page's own panel says so), or a
    // server a release behind, which has no tags and nothing to say about them.
    if (snapshot.data == null &&
        (failure == null || failure.isConnectivity || isNoSuchRoute(failure))) {
      return const SizedBox.shrink();
    }
    final notice = _notice;
    final error = _error;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Overline(l.tags_heading),
        Lede(l.tags_lede),
        if (notice != null) Gutter(child: NoticeBanner(text: notice, success: true)),
        if (error != null) Gutter(child: NoticeBanner(text: error)),
        SnapshotView<TagList>(
          snapshot: snapshot,
          onRetry: () => ref.read(tagsProvider.notifier).refresh(),
          builder: (context, list, stale) {
            final tags = list.tags;
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                if (tags.isEmpty)
                  Lede(l.tags_empty)
                else
                  for (var i = 0; i < tags.length; i++)
                    GroupedRow(
                      title: tags[i].name,
                      semanticLabel: '${tags[i].name}, ${_count(context, tags[i])}',
                      // The count opens the ledger on that tag, as the web's does. A read, so a
                      // VIEWER has it too.
                      action: TextButton(
                        onPressed: () => _showTransactions(tags[i]),
                        child: Semantics(
                          label: '${_count(context, tags[i])}, ${tags[i].name}',
                          excludeSemantics: true,
                          child: Text(_count(context, tags[i])),
                        ),
                      ),
                      first: i == 0,
                      last: i == tags.length - 1,
                      onTap: widget.canWrite ? () => _actions(tags[i], list) : null,
                    ),
                const SizedBox(height: SpaceTokens.s2),
              ],
            );
          },
        ),
      ],
    );
  }

  void _showTransactions(HouseholdTag tag) {
    ref.read(ledgerFilterFocusProvider.notifier).filter = LedgerQuery(tagId: tag.id);
    context.go(Routes.transactions);
  }

  String _count(BuildContext context, HouseholdTag tag) => tag.transactionCount == 1
      ? context.l10n.tags_countOne
      : context.l10n.tags_count('${tag.transactionCount}');
}

class _RenameDialog extends StatefulWidget {
  const _RenameDialog({required this.tag});

  final HouseholdTag tag;

  @override
  State<_RenameDialog> createState() => _RenameDialogState();
}

class _RenameDialogState extends State<_RenameDialog> {
  late final _name = TextEditingController(text: widget.tag.name);

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return AlertDialog(
      title: Text(l.tags_renameTitle(widget.tag.name)),
      content: TextField(
        controller: _name,
        autofocus: true,
        autocorrect: false,
        maxLength: maxTagLength,
        buildCounter: nearLimitCounter,
        decoration: InputDecoration(labelText: l.tags_name),
        onSubmitted: (value) => Navigator.of(context).pop(value),
      ),
      actions: [
        TextButton(onPressed: () => Navigator.of(context).pop(), child: Text(l.common_cancel)),
        FilledButton(
          onPressed: () => Navigator.of(context).pop(_name.text),
          child: Text(l.common_save),
        ),
      ],
    );
  }
}
