import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/calendar/presentation/calendar_link_section.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:material_ui/material_ui.dart';

/// Preferences → Reminders and calendars → **Calendar link**: the member's own private link
/// (ADR-0075) on a page of its own, as on the web. The section is the one Preferences carried
/// before the redesign, unchanged.
class CalendarFeedScreen extends StatelessWidget {
  const CalendarFeedScreen({super.key});

  @override
  Widget build(BuildContext context) =>
      Screen(title: context.l10n.calendar_heading, body: const CalendarLinkSection());
}
