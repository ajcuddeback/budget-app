import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/domain/requests.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

/// **Tags** on the entry form (transactions.md rule 20, UI): type a name and press Enter or comma
/// to add it as a chip, with the household's own tags suggested as you type. A name that matches
/// one the household has, in any case, is that tag; the server decides, so nothing here creates
/// one. At most ten.
///
/// Dumb: the sheet holds the chosen names and the text being typed.
class TagsField extends StatelessWidget {
  const TagsField({
    required this.controller,
    required this.chosen,
    required this.known,
    required this.onChanged,
    super.key,
  });

  final TextEditingController controller;
  final List<String> chosen;

  /// The household's tag names, for suggestions.
  final List<String> known;
  final ValueChanged<List<String>> onChanged;

  void _add(String typed) {
    final next = addTagNames(chosen, typed);
    controller.clear();
    onChanged(next.take(maxTagsPerTransaction).toList());
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final full = chosen.length >= maxTagsPerTransaction;
    final typed = controller.text.trim().toLowerCase();
    final suggestions = typed.isEmpty || full
        ? const <String>[]
        : known
              .where(
                (name) =>
                    name.toLowerCase().contains(typed) &&
                    !chosen.any((t) => t.toLowerCase() == name.toLowerCase()),
              )
              .take(5)
              .toList();

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        TextField(
          controller: controller,
          enabled: !full,
          autocorrect: false,
          textInputAction: TextInputAction.done,
          inputFormatters: [LengthLimitingTextInputFormatter(maxTagLength)],
          decoration: InputDecoration(
            labelText: l.transactions_tags,
            helperText: full
                ? l.transactions_tagLimit('$maxTagsPerTransaction')
                : l.transactions_tagsHint('$maxTagsPerTransaction'),
            helperMaxLines: 3,
          ),
          onChanged: (value) {
            // A comma ends a name, as Enter does.
            if (value.contains(',')) {
              _add(value);
            } else {
              onChanged(chosen);
            }
          },
          onSubmitted: _add,
        ),
        if (suggestions.isNotEmpty)
          Semantics(
            container: true,
            label: l.transactions_phone_tagSuggestions,
            child: Wrap(
              spacing: SpaceTokens.s2,
              children: [
                for (final name in suggestions)
                  ActionChip(label: Text(name), onPressed: () => _add(name)),
              ],
            ),
          ),
        if (chosen.isNotEmpty)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              children: [
                for (final name in chosen)
                  InputChip(
                    label: Text(name),
                    backgroundColor: c.surface,
                    deleteButtonTooltipMessage: l.transactions_tagRemove(name),
                    onDeleted: () => onChanged([
                      for (final t in chosen)
                        if (t != name) t,
                    ]),
                  ),
              ],
            ),
          ),
      ],
    );
  }
}
