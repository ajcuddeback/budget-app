import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/presentation/accounts_screen.dart'
    show subjectAndMessage;
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/categories/domain/requests.dart';
import 'package:budget_owl/features/categories/presentation/category_sheet.dart';
import 'package:budget_owl/features/categories/presentation/tags_section.dart';
import 'package:budget_owl/features/rules/presentation/rules_screen.dart';
import 'package:budget_owl/features/tags/data/tags.dart';
import 'package:budget_owl/shared/widgets/grouped_row.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// How the household classifies what its money was for (categories.md, UI), with the way to the
/// rules that file new rows (transaction-rules.md, #97).
///
/// - **Income and spending are separate groups**; children sit under their parent with a rule at
///   the start rather than a bullet, so the two levels read without relying on colour.
/// - **Deleting says your transactions are kept** — and, when it has children, that those go too.
///   That is the thing somebody is actually afraid of, answered before they commit.
/// - **Archived categories are behind a disclosure** that says how many there are.
/// - **The rules live on their own screen**, as on the web: the check-in's payee rules are rules.
/// - **Tags are listed here too** (#96), with Rename, Merge into… and Delete: [TagsSection].
/// - **A `VIEWER` sees no write control.** The API refuses one regardless.
class CategoriesScreen extends ConsumerStatefulWidget {
  const CategoriesScreen({super.key});

  @override
  ConsumerState<CategoriesScreen> createState() => _CategoriesScreenState();
}

enum _Action { addChild, edit, archive, unarchive, delete }

class _CategoriesScreenState extends ConsumerState<CategoriesScreen> {
  bool _showArchived = false;
  String? _notice;
  String? _actionError;
  String? _actionSubject;

  void _clear() {
    _notice = null;
    _actionError = null;
    _actionSubject = null;
  }

  void _said(String? notice) {
    if (notice != null && mounted) {
      setState(() {
        _clear();
        _notice = notice;
      });
    }
  }

  void _offline() => setState(() {
    _clear();
    _actionError = writesOffNow(context, ref);
  });

  Future<void> _run(Category category, Future<void> Function() action, String notice) async {
    setState(_clear);
    try {
      await action();
      _said(notice);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) {
        setState(() {
          _actionError = writeFailureText(context, ref, error);
          _actionSubject = category.name;
        });
      }
    }
  }

  Future<void> _open({required List<Category> all, Category? editing, String? parentId}) async {
    setState(_clear);
    _said(await showCategorySheet(context, all: all, editing: editing, parentId: parentId));
  }

  Future<void> _rowActions(Category category, List<Category> all) async {
    final l = context.l10n;
    final online = ref.read(reachabilityProvider).canWrite;
    final choice = await showRowActions<_Action>(
      context,
      title: l.transactions_actionsFor(category.name),
      online: online,
      actions: [
        if (category.archived)
          RowAction(_Action.unarchive, Icons.unarchive_outlined, l.categories_unarchive)
        else ...[
          // Only a true top-level row: a promoted orphan has a parent, and a third level is refused.
          if (category.parentId == null)
            RowAction(_Action.addChild, Icons.subdirectory_arrow_right, l.categories_addChild),
          RowAction(_Action.edit, Icons.edit_outlined, l.common_edit),
          RowAction(_Action.archive, Icons.archive_outlined, l.categories_archive),
        ],
        RowAction(_Action.delete, Icons.delete_outline, l.categories_delete, danger: true),
      ],
    );
    if (choice == null || !mounted) return;
    final writer = ref.read(categoriesWriterProvider);
    switch (choice) {
      case _Action.addChild:
        await _open(all: all, parentId: category.id);
      case _Action.edit:
        await _open(all: all, editing: category);
      case _Action.archive:
        final confirmed = await confirmAction(
          context,
          heading: l.categories_archiveHeading(category.name),
          message: l.categories_archiveMessage,
          action: l.categories_archive,
        );
        if (confirmed) {
          await _run(category, () => writer.archive(category), l.categories_archived);
        }
      case _Action.unarchive:
        await _run(category, () => writer.unarchive(category), l.categories_unarchived);
      case _Action.delete:
        final children = all.where((c) => c.parentId == category.id).length;
        final confirmed = await confirmAction(
          context,
          heading: l.categories_deleteHeading(category.name),
          message: children > 0
              ? l.categories_deleteMessageWithChildren('$children')
              : l.categories_deleteMessage,
          action: l.categories_delete,
          destructive: true,
        );
        if (confirmed) {
          await _run(category, () => writer.delete(category), l.categories_deleted);
        }
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final snapshot = ref.watch(categoriesProvider);
    final all = snapshot.data ?? const <Category>[];
    final hasActive = all.any((c) => !c.archived);
    final error = _actionError;

    return Screen(
      title: l.categories_title,
      onRefresh: () => Future.wait([
        ref.read(categoriesProvider.notifier).refresh(),
        ref.read(tagsProvider.notifier).refresh(),
      ]),
      actions: [
        if (canWrite && hasActive)
          TextButton.icon(
            onPressed: online ? () => _open(all: all) : _offline,
            style: online ? null : TextButton.styleFrom(foregroundColor: c.muted),
            icon: const Icon(Icons.add),
            label: Text(l.categories_add),
          ),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.categories_lede),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (error != null)
            Gutter(child: NoticeBanner(text: subjectAndMessage(_actionSubject, error))),
          SnapshotView<List<Category>>(
            snapshot: snapshot,
            onRetry: () => ref.read(categoriesProvider.notifier).refresh(),
            builder: (context, categories, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                ..._tree(context, categories, canWrite: canWrite, online: online),
                TagsSection(canWrite: canWrite),
                // #97: the payee rules are the rules, kept on their own screen.
                Overline(l.rules_title),
                Lede(l.rules_categoriesNote),
                Gutter(
                  child: Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: OutlinedButton(
                      onPressed: () => showRulesScreen(context),
                      child: Text(l.rules_manage),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  List<Widget> _tree(
    BuildContext context,
    List<Category> all, {
    required bool canWrite,
    required bool online,
  }) {
    final l = context.l10n;
    final active = all.where((c) => !c.archived).toList();
    final archived = all.where((c) => c.archived).toList()
      ..sort((a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()));
    void Function()? tap(Category category) => canWrite ? () => _rowActions(category, all) : null;

    return [
      Overline(l.categories_heading),
      if (active.isEmpty) ...[
        Lede(l.categories_emptyBody),
        if (canWrite)
          Gutter(
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: FilledButton(
                onPressed: online ? () => _open(all: all) : _offline,
                child: Text(l.categories_addFirst),
              ),
            ),
          )
        else
          Lede(l.categories_emptyReadOnly),
      ] else
        for (final group in groupByKind(active)) ...[
          _KindHeading(context.message(categoryKindKey(group.key))),
          ..._branchRows(group.value, tap),
        ],
      if (archived.isNotEmpty) ...[
        Overline(l.categories_archivedHeading),
        Gutter(
          child: Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: () => setState(() => _showArchived = !_showArchived),
              child: Text(
                _showArchived
                    ? l.categories_hideArchived('${archived.length}')
                    : l.categories_showArchived('${archived.length}'),
              ),
            ),
          ),
        ),
        if (_showArchived) ...[
          Lede(l.categories_archivedNote),
          for (var i = 0; i < archived.length; i++)
            GroupedRow(
              title: categoryTrail(context, archived[i]),
              semanticLabel: '${categoryTrail(context, archived[i])}, ${l.accounts_archivedTag}',
              muted: true,
              first: i == 0,
              last: i == archived.length - 1,
              onTap: tap(archived[i]),
            ),
        ],
      ],
    ];
  }

  List<Widget> _branchRows(List<CategoryBranch> branches, void Function()? Function(Category) tap) {
    final rows = <(Category, bool)>[
      for (final branch in branches) ...[
        (branch.parent, false),
        for (final child in branch.children) (child, true),
      ],
    ];
    return [
      for (var i = 0; i < rows.length; i++)
        GroupedRow(
          title: rows[i].$1.name,
          semanticLabel: rows[i].$2 ? categoryTrail(context, rows[i].$1) : rows[i].$1.name,
          indent: rows[i].$2,
          first: i == 0,
          last: i == rows.length - 1,
          onTap: tap(rows[i].$1),
        ),
    ];
  }
}

/// "Bills › Utilities": the phone's separator, which the bundled font draws and which mirrors in
/// right-to-left (mobile-app.md, Departures: the web's arrow drew as a box).
String categoryTrail(BuildContext context, Category category) {
  final parent = category.parentName;
  return parent == null
      ? category.name
      : context.l10n.transactions_categoryTrail(parent, category.name);
}

class _KindHeading extends StatelessWidget {
  const _KindHeading(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.fromSTEB(
      SpaceTokens.s4,
      SpaceTokens.s3,
      SpaceTokens.s4,
      SpaceTokens.s1,
    ),
    child: Semantics(
      header: true,
      child: Text(text, style: Theme.of(context).textTheme.titleSmall),
    ),
  );
}
