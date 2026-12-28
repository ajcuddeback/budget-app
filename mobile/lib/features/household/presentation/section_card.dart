import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/current_user.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// One block of a settings screen: a heading, optional actions beside it, and its content — the
/// web's `.card` with its `.card-title` (household, preferences and the admin console).
class SectionCard extends StatelessWidget {
  const SectionCard({required this.title, required this.children, this.action, super.key});

  final String title;
  final Widget? action;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: Card(
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              // A Wrap, so at large text the action moves under the heading instead of
              // squeezing it into a column of single letters.
              Wrap(
                alignment: WrapAlignment.spaceBetween,
                crossAxisAlignment: WrapCrossAlignment.center,
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s2,
                children: [
                  Semantics(header: true, child: Text(title, style: text.titleMedium)),
                  ?action,
                ],
              ),
              const SizedBox(height: SpaceTokens.s3),
              ...children,
            ],
          ),
        ),
      ),
    );
  }
}

/// A small label: a role, "You", "Administrator", an account's status.
class Tag extends StatelessWidget {
  const Tag(this.text, {this.strong = false, super.key});

  final String text;

  /// The accent-edged variant, for the one row that stands out (the caller, the administrator).
  final bool strong;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Container(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s2,
        vertical: SpaceTokens.s1 / 2,
      ),
      decoration: BoxDecoration(
        color: strong ? Color.alphaBlend(c.brand.withAlpha(36), c.card) : c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        border: Border.all(color: strong ? c.brand : c.divider),
      ),
      child: Text(text, style: Theme.of(context).textTheme.labelMedium?.copyWith(color: c.text)),
    );
  }
}

/// A line of muted help under a field or a control.
class Hint extends StatelessWidget {
  const Hint(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
    child: Text(
      text,
      style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted),
    ),
  );
}

/// One option of a [ChoiceField]. `ltr` for a label that reads left to right in every language —
/// a currency code and its symbol — which a mirrored layout would otherwise reorder.
typedef Choice = ({String value, String label, bool ltr});

/// A choice from a list (a currency, a language): never typed.
///
/// The chosen value is drawn on **one line**, with an ellipsis when large text will not fit it; the
/// open menu shows every option in full. (A wrapped value was clipped to its first line.)
class ChoiceField extends StatelessWidget {
  const ChoiceField({
    required this.value,
    required this.choices,
    required this.label,
    required this.onChanged,
    this.hint,
    this.validator,
    this.showLabel = true,
    super.key,
  });

  final String? value;
  final List<Choice> choices;
  final String label;

  /// False under a [SettingsRow] that already says the label: it is then the field's semantics
  /// label only, not drawn twice.
  final bool showLabel;
  final String? hint;
  final ValueChanged<String?>? onChanged;
  final FormFieldValidator<String>? validator;

  @override
  Widget build(BuildContext context) =>
      Semantics(label: showLabel ? null : label, child: _field(context));

  Widget _field(BuildContext context) => DropdownButtonFormField<String>(
    initialValue: value,
    isExpanded: true,
    menuMaxHeight: 400,
    decoration: InputDecoration(
      labelText: showLabel ? label : null,
      helperText: hint,
      helperMaxLines: 12,
    ),
    selectedItemBuilder: (_) => [
      for (final choice in choices)
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: Text(
            choice.label,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            textDirection: choice.ltr ? TextDirection.ltr : null,
          ),
        ),
    ],
    items: [
      for (final choice in choices)
        DropdownMenuItem(
          value: choice.value,
          child: Text(choice.label, textDirection: choice.ltr ? TextDirection.ltr : null),
        ),
    ],
    onChanged: onChanged,
    validator: validator,
  );
}

/// The sentence for a write that did not go through. A write the phone refused before sending
/// (offline, or the server's version not yet confirmed this launch) says which of the two it was,
/// as the disabled controls do (`writesOffText`); anything the server answered is its translated
/// code.
String writeErrorText(BuildContext context, WidgetRef ref, AppError error) {
  final reachability = ref.read(reachabilityProvider);
  return error.kind == AppErrorKind.offline && !reachability.canWrite
      ? writesOffText(context.l10n, reachability)
      : context.errorMessage(error);
}

/// A role's name, in the web's words (`role.OWNER` …).
String roleLabel(AppLocalizations l, Role role) => switch (role) {
  Role.owner => l.role_OWNER,
  Role.member => l.role_MEMBER,
  Role.viewer => l.role_VIEWER,
};

/// The web's role chips: Owner brand (no icon), Member by-hand (pencil), Viewer info (eye).
ChipTone roleTone(Role role) => switch (role) {
  Role.owner => ChipTone.brand,
  Role.member => ChipTone.byHand,
  Role.viewer => ChipTone.info,
};

/// What a role may do, in the web's words (`role.OWNER.description` …).
String roleDescription(AppLocalizations l, Role role) => switch (role) {
  Role.owner => l.role_OWNER_description,
  Role.member => l.role_MEMBER_description,
  Role.viewer => l.role_VIEWER_description,
};

/// The web's `--shadow-2` and `--ring-card` for a card, from roles: the scrim's base (warm brown in
/// light, black in dark) at the sheet's own alphas. Local to the settings screens until the shared
/// card lands (redesign-a components).
List<BoxShadow> cardShadow(BuildContext context) {
  final c = context.colors;
  final dark = Theme.of(context).brightness == Brightness.dark;
  final base = c.scrim.withValues(alpha: 1);
  return [
    BoxShadow(
      color: base.withValues(alpha: dark ? 0.35 : 0.05),
      offset: const Offset(0, 2),
      blurRadius: dark ? 6 : 4,
    ),
    BoxShadow(
      color: base.withValues(alpha: dark ? 0.5 : 0.12),
      offset: Offset(0, dark ? 10 : 8),
      blurRadius: 24,
      spreadRadius: dark ? -8 : -6,
    ),
  ];
}

/// The 6 % hairline every card carries (`--ring-card`): brown on light, cream on dark.
Color cardRing(BuildContext context) {
  final c = context.colors;
  return Theme.of(context).brightness == Brightness.dark
      ? c.ink.withValues(alpha: 0.06)
      : c.scrim.withValues(alpha: 1).withValues(alpha: 0.06);
}

/// A card of settings rows (Redesign (A), Settings): `--surface`, `--radius-lg`, `--shadow-2`, a
/// display-face heading, then rows divided by `--line`.
class SettingsCard extends StatelessWidget {
  const SettingsCard({required this.children, this.title, this.action, this.lede, super.key});

  final String? title;

  /// Beside the heading, such as **Invite someone**.
  final Widget? action;

  /// One quiet line under the heading.
  final String? lede;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final heading = title;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      // The shadow on a box of its own, the ground on a Material, so a ListTile's ink inside
      // still shows.
      child: DecoratedBox(
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(RadiusTokens.lg),
          boxShadow: cardShadow(context),
        ),
        child: Material(
          color: c.surface,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(RadiusTokens.lg),
            side: BorderSide(color: cardRing(context)),
          ),
          child: Padding(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s5),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (heading != null) ...[
                  Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: SpaceTokens.s2,
                    runSpacing: SpaceTokens.s2,
                    children: [
                      Semantics(header: true, child: Text(heading, style: text.titleLarge)),
                      ?action,
                    ],
                  ),
                  if (lede case final lede?)
                    Padding(
                      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                      child: Text(lede, style: text.bodySmall?.copyWith(color: c.ink3)),
                    ),
                  const SizedBox(height: SpaceTokens.s2),
                ],
                for (final (index, child) in children.indexed) ...[
                  if (index > 0 && child is SettingsRow && children[index - 1] is SettingsRow)
                    Divider(height: 1, color: c.line),
                  child,
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// One row of a [SettingsCard]: a label, one hint line, and a control at the end. At large text,
/// or when the control is wide, the control moves under the words instead of squeezing them.
class SettingsRow extends StatelessWidget {
  const SettingsRow({
    required this.label,
    this.hint,
    this.hintColor,
    this.control,
    this.below,
    this.leading,
    super.key,
  });

  final String label;
  final String? hint;

  /// The hint's colour when it carries a state (`--warning`, `--negative`); `--ink-3` otherwise.
  final Color? hintColor;

  /// A button, a switch or a chip.
  final Widget? control;

  /// A full-width control under the words: a segmented choice, a dropdown.
  final Widget? below;
  final Widget? leading;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final words = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(label, style: text.titleMedium),
        if (hint case final hint?)
          Text(hint, style: text.bodySmall?.copyWith(color: hintColor ?? c.ink3)),
      ],
    );
    final large = MediaQuery.textScalerOf(context).scale(10) > 15;
    final head = Row(
      children: [
        if (leading case final leading?) ...[leading, const SizedBox(width: SpaceTokens.s3)],
        Expanded(child: words),
      ],
    );
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
      child: Padding(
        padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (control case final control? when !large)
              Row(
                children: [
                  Expanded(child: head),
                  const SizedBox(width: SpaceTokens.s3),
                  control,
                ],
              )
            else ...[
              head,
              if (control case final control?) ...[
                const SizedBox(height: SpaceTokens.s2),
                Align(alignment: AlignmentDirectional.centerStart, child: control),
              ],
            ],
            if (below case final below?) ...[const SizedBox(height: SpaceTokens.s2), below],
          ],
        ),
      ),
    );
  }
}
