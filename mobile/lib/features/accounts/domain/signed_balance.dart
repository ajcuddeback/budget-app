/// A balance typed as a figure and a side, never as a minus sign (#147) — the web's
/// `signed-balance.ts`, rule for rule.
///
/// Keyboards do not reliably offer a minus: the iPhone number pad has none, and Samsung hides it
/// in a combined `.-` key. So a balance field asks for the figure, unsigned, and has an explicit
/// choice beside it for which side of zero it is on. The ledger's own sign is put back on here,
/// and nowhere else; the API still takes and sends a signed string (ADR-0006).
///
/// **A card is asked what is owed**, as the bank shows it: owing 523.10 is stored as `-523.10`,
/// the ledger's sign for a card. Being in credit is the other side. **Any other account** is
/// asked what it holds: in the black is positive, overdrawn negative.
///
/// Nothing here parses an amount. The figure stays the string that was typed; only its sign moves.
library;

final RegExp _zero = RegExp(r'^0*(\.0*)?$');
final RegExp _leadingSign = RegExp(r'^\s*([+-]+)');

/// The side a field starts on when there is no figure yet: a card owes, an account holds.
bool startingNegative({required bool card}) => card;

/// True when the figure is zero, or empty: no side to show and no sign to send.
bool isZeroFigure(String figure) => _zero.hasMatch(figure.trim());

/// The signed string to send for a figure and a side. An empty figure stays empty, a zero is never
/// given a minus, and anything that is not a figure is passed on for the validator to refuse.
String toLedger(String figure, {required bool negative}) {
  final trimmed = figure.trim();
  if (trimmed.isEmpty || isZeroFigure(trimmed) || !negative) return trimmed;
  return '-$trimmed';
}

/// A signed ledger string split into a figure and a side (`negative`: below zero), for the field.
({String figure, bool negative}) fromLedger(String ledger, {required bool card}) {
  final trimmed = ledger.trim();
  final minus = trimmed.startsWith('-');
  final figure = minus || trimmed.startsWith('+') ? trimmed.substring(1) : trimmed;
  return (figure: figure, negative: isZeroFigure(figure) ? startingNegative(card: card) : minus);
}

/// A sign typed at the front of the figure, for a keyboard that has one: the figure without it,
/// and the side it chose (`null` when none was typed).
///
/// It is read against the field's own label, which is the reading the choice beside it then shows:
/// a minus on *Balance* is overdrawn, and a minus on *Owed* is owed less than nothing, so in credit.
/// A plus is the label's own side.
({String figure, bool? negative}) readTypedSign(String typed, {required bool card}) {
  final lead = _leadingSign.firstMatch(typed);
  if (lead == null) return (figure: typed, negative: null);
  final minus = lead.group(1)!.endsWith('-');
  return (figure: typed.substring(lead.end), negative: card ? !minus : minus);
}
