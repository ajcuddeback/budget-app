import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:flutter_test/flutter_test.dart';

/// The asset shapes at the JSON boundary, and the bodies the sheet sends — the web's
/// `asset-text.ts` builders, which the phone must agree with byte for byte.
void main() {
  const car = <String, Object?>{
    'id': 'ast-0001',
    'name': 'Subaru Outback',
    'kind': 'VEHICLE',
    'currency': 'USD',
    'valuation': 'MANUAL',
    'value': '16500.0000',
    'valueAsOf': '2026-08-15',
    'metal': null,
    'quantity': null,
    'unit': null,
    'purity': null,
    'price': null,
    'debtId': 'deb-0002',
    'debtName': 'Car loan',
    'debtBalance': '10650.0000',
    'debtCurrency': 'USD',
    'equity': '5850.0000',
    'equityReason': null,
    'note': null,
    'version': 1,
  };
  final sovereigns = <String, Object?>{
    ...car,
    'id': 'ast-0002',
    'name': 'Gold sovereigns',
    'kind': 'PRECIOUS_METAL',
    'valuation': 'LIVE_PRICE',
    'value': '5511.5800',
    'valueAsOf': null,
    'metal': 'GOLD',
    'quantity': '79.880000',
    'unit': 'GRAM',
    'purity': '0.9167',
    'price': {'price': '2341.1000', 'currency': 'USD', 'takenAt': '2026-08-20T09:12:00Z'},
    'debtId': null,
    'debtName': null,
    'debtBalance': null,
    'debtCurrency': null,
    'equity': null,
    'equityReason': 'no-debt',
  };

  group('reading', () {
    test('an asset keeps every figure as the server sent it', () {
      final asset = Asset.fromJson(car);

      expect(asset.value, '16500.0000');
      expect(asset.equity, '5850.0000');
      expect(asset.debtName, 'Car loan');
      expect(asset.isLive, isFalse);
    });

    test('a live holding carries its price and when it was taken', () {
      final asset = Asset.fromJson(sovereigns);

      expect(asset.isLive, isTrue);
      expect(asset.price!.price, '2341.1000');
      expect(asset.price!.takenAt, DateTime.utc(2026, 8, 20, 9, 12));
      expect(trimDecimal(asset.quantity!), '79.88');
    });

    test('a live holding with no price has no value rather than zero', () {
      final asset = Asset.fromJson({...sovereigns, 'value': null, 'price': null});

      expect(asset.value, isNull);
    });

    test('an amount that is not an amount, or a number for one, is refused at the boundary', () {
      expect(() => Asset.fromJson({...car, 'value': 16500}), throwsA(isA<UnexpectedJson>()));
      expect(() => Asset.fromJson({...car, 'value': 'lots'}), throwsA(isA<UnexpectedJson>()));
      expect(
        () => Asset.fromJson({...sovereigns, 'quantity': '1e3'}),
        throwsA(isA<UnexpectedJson>()),
      );
    });

    test('a kind from a newer server is shown with the other assets', () {
      expect(Asset.fromJson({...car, 'kind': 'ARTWORK'}).kind, 'OTHER');
    });

    test('net worth reads its parts, what is left out, and the trend', () {
      final worth = NetWorth.fromJson({
        'currency': 'USD',
        'netWorth': '8585.1200',
        'assets': '26783.4100',
        'accounts': '8281.7100',
        'debts': '26480.0000',
        'assetsByKind': [
          {'kind': 'VEHICLE', 'total': '16500.0000', 'count': 1},
        ],
        'notInTotal': [
          {
            'part': 'ACCOUNT',
            'id': 'acc-0004',
            'name': 'Berlin Savings',
            'amount': '1200.0000',
            'currency': 'EUR',
          },
        ],
        'trend': [
          {'month': '2026-06', 'asOf': '2026-06-30', 'assets': '23198.8900'},
        ],
        'assetCount': 4,
      });

      expect(worth.netWorth, '8585.1200');
      expect(worth.notInTotal.single.currency, 'EUR');
      expect(worth.trend.single.month, '2026-06');
      expect(worth.assetCount, 4);
    });
  });

  group('writing', () {
    test('a home is created with its value, date and loan, and no metal facts', () {
      final body = createAssetBody(
        const AssetForm(
          name: ' Home ',
          kind: 'PROPERTY',
          valuation: 'LIVE_PRICE',
          value: '410000',
          valueAsOf: '2026-11-02',
          metal: 'GOLD',
          debtId: 'deb-0004',
        ),
      );

      expect(body, {
        'name': 'Home',
        'kind': 'PROPERTY',
        'valuation': 'MANUAL',
        'value': '410000',
        'valueAsOf': '2026-11-02',
        'debtId': 'deb-0004',
      });
    });

    test('a live holding is created with its metal facts and no value or currency', () {
      final body = createAssetBody(
        const AssetForm(
          name: 'Coins',
          kind: 'PRECIOUS_METAL',
          valuation: 'LIVE_PRICE',
          value: '9',
          currency: 'EUR',
          metal: 'GOLD',
          quantity: '2',
          purity: '0.9167',
        ),
      );

      expect(body, {
        'name': 'Coins',
        'kind': 'PRECIOUS_METAL',
        'valuation': 'LIVE_PRICE',
        'metal': 'GOLD',
        'quantity': '2',
        'unit': 'TROY_OUNCE',
        'purity': '0.9167',
      });
    });

    test('an edit sends only what changed, a value with its date', () {
      final asset = Asset.fromJson(car);

      expect(
        assetPatch(
          asset,
          const AssetForm(
            name: 'Subaru Outback',
            kind: 'VEHICLE',
            valuation: 'MANUAL',
            value: '16500',
            valueAsOf: '2026-08-15',
            debtId: 'deb-0002',
          ),
        ),
        isEmpty,
      );
      expect(
        assetPatch(
          asset,
          const AssetForm(
            name: 'Subaru Outback',
            kind: 'VEHICLE',
            valuation: 'MANUAL',
            value: '16000',
            valueAsOf: '2026-08-15',
          ),
        ),
        {'value': '16000', 'valueAsOf': '2026-08-15', 'debtId': null},
      );
    });

    test('an unchanged weight is not sent again however its zeros are written', () {
      final asset = Asset.fromJson(sovereigns);

      expect(
        assetPatch(
          asset,
          const AssetForm(
            name: 'Gold sovereigns',
            kind: 'PRECIOUS_METAL',
            valuation: 'LIVE_PRICE',
            metal: 'GOLD',
            quantity: '79.88',
            unit: 'GRAM',
            purity: '0.9167',
          ),
        ),
        isEmpty,
      );
    });
  });

  group('the house price index (#150)', () {
    final home = <String, Object?>{
      ...car,
      'id': 'ast-0005',
      'name': 'Maple Street house',
      'kind': 'PROPERTY',
      'value': '391172.6000',
      'valueAsOf': '2026-09-30',
      'debtId': null,
      'debtName': null,
      'debtBalance': null,
      'debtCurrency': null,
      'equity': null,
      'equityReason': 'no-debt',
      'version': 4,
      'valueSource': 'INDEX',
      'estimate': 'HOUSE_PRICE_INDEX',
      'homeIndex': {
        'area': 'STATE',
        'placeId': 'OH',
        'placeName': 'Ohio',
        'series': 'PURCHASE_ONLY',
        'period': '2026-Q3',
        'heldBack': false,
      },
    };
    AssetForm form({
      String name = 'Maple Street house',
      String value = '391172.6',
      String valueAsOf = '2026-09-30',
      bool followIndex = true,
      String indexArea = 'STATE',
      String indexPlaceId = 'OH',
    }) => AssetForm(
      name: name,
      kind: 'PROPERTY',
      valuation: 'MANUAL',
      value: value,
      valueAsOf: valueAsOf,
      followIndex: followIndex,
      indexArea: indexArea,
      indexPlaceId: indexPlaceId,
    );

    test('a home that follows the index reads its estimate, area and quarter', () {
      final asset = Asset.fromJson(home);

      expect(asset.followsIndex, isTrue);
      expect(asset.valueSource, 'INDEX');
      expect(asset.homeIndex!.placeName, 'Ohio');
      expect(asset.homeIndex!.period, '2026-Q3');
      expect(asset.homeIndex!.heldBack, isFalse);
    });

    test('a server a release behind sends neither, and a newer source is not a refusal', () {
      final old = Asset.fromJson(car);
      expect(old.estimate, isNull);
      expect(old.homeIndex, isNull);

      final newer = Asset.fromJson({...home, 'valueSource': 'SOMETHING_NEW', 'estimate': 'X'});
      expect(newer.valueSource, isNull);
      expect(newer.followsIndex, isFalse);
    });

    test('a rename never mentions the estimate', () {
      expect(assetPatch(Asset.fromJson(home), form(name: 'Our house')), {'name': 'Our house'});
    });

    test('ticking the box on a typed home starts it, with the area chosen', () {
      final typed = Asset.fromJson({
        ...home,
        'valueSource': 'MANUAL',
        'estimate': null,
        'homeIndex': null,
      });

      expect(assetPatch(typed, form(indexArea: 'METRO', indexPlaceId: '18140')), {
        'estimate': 'HOUSE_PRICE_INDEX',
        'indexArea': 'METRO',
        'indexPlaceId': '18140',
      });
    });

    test('unticking it stops it with an explicit null', () {
      expect(assetPatch(Asset.fromJson(home), form(followIndex: false)), {'estimate': null});
    });

    test('a value typed with the box cleared is only the value; ticked, it follows on', () {
      final asset = Asset.fromJson(home);

      expect(
        assetPatch(asset, form(value: '450000', valueAsOf: '2026-11-01', followIndex: false)),
        {'value': '450000', 'valueAsOf': '2026-11-01'},
      );
      expect(assetPatch(asset, form(value: '450000', valueAsOf: '2026-11-01')), {
        'value': '450000',
        'valueAsOf': '2026-11-01',
        'estimate': 'HOUSE_PRICE_INDEX',
        'indexArea': 'STATE',
        'indexPlaceId': 'OH',
      });
    });

    test('a car never sends it', () {
      expect(
        assetPatch(
          Asset.fromJson(car),
          const AssetForm(
            name: 'Subaru Outback',
            kind: 'VEHICLE',
            valuation: 'MANUAL',
            value: '16500',
            valueAsOf: '2026-08-15',
            debtId: 'deb-0002',
            followIndex: true,
            indexPlaceId: 'OH',
          ),
        ),
        isEmpty,
      );
    });
  });
}
