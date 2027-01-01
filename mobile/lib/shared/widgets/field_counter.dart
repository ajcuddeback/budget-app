import 'package:material_ui/material_ui.dart';

/// How close to its limit a field's text is before the "78/80" counter is drawn.
const int counterShownWithin = 10;

/// A field's character counter, drawn only as the text nears the limit.
///
/// Flutter draws "0/80" under every field with a `maxLength`, which on a phone reads as clutter:
/// the counter only helps once the limit is close. So a field passes this as its `buildCounter`:
/// the limit is still enforced, and the counter appears once the text is within
/// [counterShownWithin] characters of it. A short field — a currency code, the last four digits, a
/// day of the month — is never counted at all, since the limit there is the field's own shape.
Widget? nearLimitCounter(
  BuildContext context, {
  required int currentLength,
  required int? maxLength,
  required bool isFocused,
}) {
  if (maxLength == null || maxLength <= counterShownWithin) return null;
  final remaining = maxLength - currentLength;
  if (remaining > counterShownWithin) return null;
  final theme = Theme.of(context);
  return Text(
    '$currentLength/$maxLength',
    style: theme.inputDecorationTheme.helperStyle,
    overflow: TextOverflow.ellipsis,
    semanticsLabel: MaterialLocalizations.of(context).remainingTextFieldCharacterCount(remaining),
  );
}
