import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';

/// A card payment made by pairing that has paid more items since cannot be split (ADR-0082): the
/// phone says what to do, never a generic error.
void main() {
  test('a refused split of a card payment says to undo the later payment first', () {
    final error = AppError.fromProblem(409, {
      'status': 409,
      'code': 'card-payment-allocated',
      'params': {'reason': 'paid-since'},
    });

    expect(
      errorText(AppLocalizationsEn(), error, 'en_US'),
      'Undo the later card payment first, then split this one.',
    );
  });
}
