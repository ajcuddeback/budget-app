import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/vehicle.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/asset_card_steps.dart';
import '../../support/asset_values_shape.dart';
import '../../support/harness.dart';
import '../../support/vehicle_shape.dart';
import '../plans_harness.dart';

/// A car's details and its estimated value (#151): the domain rules, and the car's screen against
/// the recorded household with its value routes ([ValuesFake]) and the vehicle routes written here
/// by hand. The phone never asks NHTSA: Look up goes to this server, which here is the fixture.
void main() {
  const details = <String, Object?>{
    'modelYear': 2021,
    'make': 'Subaru',
    'model': 'Outback',
    'trim': 'Premium',
    'vinEnding': '123456',
    'purchasePrice': '32000.0000',
    'purchaseDate': '2023-03-15',
    'boughtNew': false,
    'newCarFirstYear': false,
    'estimateRate': '15.0',
    'estimateFrom': 'PURCHASE',
    'estimateStartValue': '32000.0000',
    'estimateStartDate': '2023-03-15',
  };

  Asset car({String? estimate = 'DEPRECIATION', Map<String, Object?> vehicle = details}) =>
      Asset.fromJson({
        'id': 'ast-0001',
        'name': 'Subaru Outback',
        'kind': 'VEHICLE',
        'currency': 'USD',
        'valuation': 'MANUAL',
        'value': '26520.0000',
        'valueAsOf': '2024-05-15',
        'version': 4,
        'valueSource': 'ESTIMATE',
        'estimate': estimate,
        'vehicle': vehicle,
      });

  group('the rules', () {
    test('a VIN is 17 letters and digits without I, O or Q, in any case', () {
      expect(isVin(' 19xfc1f35me000000 '), isTrue);
      for (final bad in ['19XFC1F35ME00000', '19XFC1F35ME00000O', '19XFC1F35ME00000I', 'Q' * 17]) {
        expect(isVin(bad), isFalse, reason: bad);
      }
      expect(normalizeVin(' 19xfc1f35me000000 '), '19XFC1F35ME000000');
    });

    test('a model year is 1900 to 2100, or nothing', () {
      expect(isModelYear(''), isTrue);
      expect(isModelYear('2021'), isTrue);
      for (final bad in ['1899', '2101', '21', '20x1']) {
        expect(isModelYear(bad), isFalse, reason: bad);
      }
    });

    test('a yearly rate is 5 to 40 with one decimal at most, compared as whole tenths', () {
      for (final good in ['5', '15', '12.5', '40', '40.0']) {
        expect(isYearlyRate(good), isTrue, reason: good);
      }
      for (final bad in ['4.9', '40.1', '0', '15.25', '-5', '1e1', '']) {
        expect(isYearlyRate(bad), isFalse, reason: bad);
      }
    });
  });

  group('the models', () {
    test('read the details, and keep every amount as the server wrote it', () {
      final v = car().vehicle!;

      expect(v.title, '2021 Subaru Outback Premium');
      expect(v.purchasePrice, '32000.0000');
      expect(v.estimateStartValue, '32000.0000');
      expect(v.vinEnding, '123456');
      expect(v.estimateShowsFrom, isNull);
      expect(
        car(vehicle: {...details, 'estimateShowsFrom': '2024-06-15'}).vehicle!.estimateShowsFrom,
        '2024-06-15',
      );
    });

    test('read a source or a start this build does not know without refusing the car', () {
      final asset = Asset.fromJson({
        'id': 'ast-0001',
        'name': 'Car',
        'kind': 'VEHICLE',
        'currency': 'USD',
        'valuation': 'MANUAL',
        'version': 1,
        'valueSource': 'SOMETHING_NEW',
        'vehicle': {...details, 'estimateFrom': 'SOMETHING_NEW'},
      });

      expect(asset.valueSource, isNull);
      expect(asset.vehicle!.estimateFrom, isNull);
    });

    test('read a car from a server a release behind as having no details', () {
      final old = Asset.fromJson({
        'id': 'ast-0001',
        'name': 'Car',
        'kind': 'VEHICLE',
        'currency': 'USD',
        'valuation': 'MANUAL',
        'version': 1,
      });

      expect(old.vehicle, isNull);
      expect(old.estimate, isNull);
    });
  });

  group('the request', () {
    test(
      'replaces the details, keeps the VIN when the field is empty, says the estimate is on',
      () {
        final asset = car();

        expect(vehicleBody(asset, VehicleForm.from(asset)), {
          'modelYear': 2021,
          'make': 'Subaru',
          'model': 'Outback',
          'trim': 'Premium',
          'purchasePrice': '32000',
          'purchaseDate': '2023-03-15',
          'boughtNew': false,
          'yearlyRate': '15',
          'estimate': 'DEPRECIATION',
          'startFrom': 'PURCHASE',
          'version': 4,
        });
      },
    );

    test('sends a typed VIN upper-cased, and forgets one only when asked', () {
      final asset = car();
      final form = VehicleForm.from(asset);

      expect(
        vehicleBody(asset, form.copyWith(vin: '19xfc1f35me000000'))['vin'],
        '19XFC1F35ME000000',
      );
      final forgot = vehicleBody(asset, form.copyWith(forgetVin: true));
      expect(forgot.containsKey('vin'), isTrue);
      expect(forgot['vin'], isNull);
    });

    test('turns the estimate off with an explicit null, and says nothing when it was never on', () {
      final on = car();
      final off = car(estimate: null);

      final turnedOff = vehicleBody(on, VehicleForm.from(on).copyWith(estimate: false));
      expect(turnedOff.containsKey('estimate'), isTrue);
      expect(turnedOff['estimate'], isNull);
      final never = vehicleBody(off, VehicleForm.from(off));
      expect(never.containsKey('estimate'), isFalse);
      expect(never.containsKey('startFrom'), isFalse);
    });

    test('starts the curve from a typed value newer than the purchase when none was chosen', () {
      final asset = Asset.fromJson({
        'id': 'ast-0001',
        'name': 'Car',
        'kind': 'VEHICLE',
        'currency': 'USD',
        'valuation': 'MANUAL',
        'value': '18500.0000',
        'valueAsOf': '2026-06-01',
        'version': 1,
        'valueSource': 'MANUAL',
        'vehicle': {...details, 'estimateFrom': null, 'estimateRate': null},
      });

      final form = VehicleForm.from(asset);
      expect(form.startFrom, 'VALUE');
      expect(form.yearlyRate, '15');
    });

    test('a lookup fills only what it knew', () {
      final form = VehicleForm.from(car()).copyWith(trim: 'Sport');

      final filled = form.withDecoded(const VinDecoded(modelYear: 2022, make: 'SUBARU'));
      expect(filled.modelYear, '2022');
      expect(filled.make, 'SUBARU');
      expect(filled.model, 'Outback');
      expect(filled.trim, 'Sport');
    });
  });

  group('the screen', () {
    late VehicleFake fake;

    Future<Plans> open(
      WidgetTester tester, {
      String who = 'owner',
      bool lookup = false,
      String? showsFrom,
    }) {
      fake = VehicleFake(
        lookupOn: lookup,
        showsFrom: showsFrom,
        values: ValuesFake(canWrite: who != 'viewer'),
      );
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: who == 'viewer' ? 'viewer' : 'plans',
        prepare: fake.installOn,
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
          await openKind(tester, 'Vehicles');
        },
      );
    }

    Finder text(String t) => find.textContaining(t, skipOffstage: false);

    testWidgets('says what the car is, the end of its VIN, what was paid and the estimate', (
      tester,
    ) async {
      final p = await open(tester);

      expect(text('About this car'), findsWidgets);
      expect(text('2021 Subaru Outback Premium'), findsOneWidget);
      expect(text('VIN ends in 123456'), findsOneWidget);
      expect(text(r'Bought for $32,000.00'), findsOneWidget);
      expect(
        text(r'Estimated: bought for $32,000.00 in March 2023, about 15% a year'),
        findsWidgets,
      );
      expect(p.server.misses, isEmpty);
    });

    testWidgets('says when the estimate takes over from a typed value, and only then', (
      tester,
    ) async {
      const waiting = 'Showing the value you entered until the estimate takes over on';

      await open(tester, showsFrom: '2026-09-15');
      expect(text(waiting), findsOneWidget);

      await open(tester);
      expect(text(waiting), findsNothing);
    });

    testWidgets('saves the details and turns the estimate off with an explicit null', (
      tester,
    ) async {
      final p = await open(tester);

      await p.press('Edit details');
      await tapVisible(tester, find.widgetWithText(CheckboxListTile, 'Estimate its value for me'));
      await p.press('Save details');

      expect(p.writes, contains('PUT /api/assets/ast-0001/vehicle'));
      final body = fake.sent.single! as Map<String, Object?>;
      expect(body.containsKey('estimate'), isTrue);
      expect(body['estimate'], isNull);
      expect(body['purchasePrice'], '32000');
      expect(body.containsKey('vin'), isFalse, reason: 'an empty field keeps the saved VIN');
      expect(text('Details saved.'), findsOneWidget);
      expect(text('Not estimated. Its value is what you enter.'), findsOneWidget);
    });

    testWidgets('offers Look up only while it is on, and it fills what the VIN said', (
      tester,
    ) async {
      final p = await open(tester, lookup: true);

      await p.press('Edit details');
      // Word for word, as on the web.
      expect(text("Sends only the VIN, to the US government's free decoder."), findsOneWidget);
      // Not a VIN: nothing is sent.
      await tester.enterText(find.widgetWithText(TextFormField, 'VIN'), '19XFC1F35ME00000O');
      await p.press('Fill in from the VIN');
      expect(fake.lookups, 0);
      expect(text('A VIN is 17 letters and digits, without I, O or Q.'), findsOneWidget);

      await tester.enterText(find.widgetWithText(TextFormField, 'VIN'), '4s4bsanc5k3000000');
      await p.press('Fill in from the VIN');

      expect(fake.sent.single, {'vin': '4S4BSANC5K3000000'});
      expect(find.widgetWithText(TextFormField, '2019'), findsOneWidget);
      expect(text('Filled in from the VIN. Check it, then save.'), findsOneWidget);
      expect(p.writes.where((w) => w.startsWith('PUT')), isEmpty, reason: 'nothing saved yet');
    });

    testWidgets('offers no Look up while it is off', (tester) async {
      final p = await open(tester);

      await p.press('Edit details');

      expect(find.widgetWithText(OutlinedButton, 'Fill in from the VIN'), findsNothing);
      expect(text("Sends only the VIN, to the US government's free decoder."), findsNothing);
    });

    testWidgets('shows a viewer the details and no way to change them', (tester) async {
      await open(tester, who: 'viewer');

      expect(text('2021 Subaru Outback Premium'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Edit details'), findsNothing);
    });
  });
}
