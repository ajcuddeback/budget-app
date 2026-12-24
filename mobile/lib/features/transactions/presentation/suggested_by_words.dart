import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';

/// Why the server suggested a candidate, in words.
extension SuggestedByWords on SuggestedBy? {
  /// The reason, or null when there is none to give: a field's hint then stays the plain one.
  String? reason(AppLocalizations l) => switch (this) {
    SuggestedBy.ruleMatch => l.planLink_suggestedRule,
    SuggestedBy.nameMatch => l.planLink_suggestedName,
    SuggestedBy.other || null => null,
  };

  /// As a tag on a suggested row: a reason this phone has no words for is still the server's
  /// suggestion, and reads "Suggested".
  String tag(AppLocalizations l) => reason(l) ?? l.planLink_phone_suggested;
}
