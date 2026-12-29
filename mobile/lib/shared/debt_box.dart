/// Whether "Also record it against {debt}" starts ticked: the one rule every place a bill can be
/// marked paid uses (Bills, Use a transaction, the weekly check-in), so the same bill is never paid
/// down from one screen and not from another (#176).
///
/// Ticked whenever the bill pays a debt, unless a payment was already logged on that debt in the
/// bill's month: that one may be this very payment, so the person decides.
bool debtBoxTicked({required bool offered, required Object? loggedThisMonth}) =>
    offered && (loggedThisMonth == null || mayBeOnTheLoan(loggedThisMonth));

/// A payment beside the box that only *may* be this one (0.8.3, `mayBe`).
abstract interface class MayBeOnTheLoan {
  /// True when the server would hold the loan's payment back and ask in Needs you.
  bool get mayBe;
}

/// Whether the payment beside the box only may be this one (`mayBe`, 0.8.3): the server holds the
/// loan's payment back and asks in Needs you, so the box starts as it would with nothing logged and
/// the screen says "This may already be on the loan" rather than unticking it as a fact.
bool mayBeOnTheLoan(Object? logged) => logged is MayBeOnTheLoan && logged.mayBe;

/// The payment known to be on the loan beside the box, or null: the one a tick past "already
/// logged" is a second payment against (`secondDebtPayment`). One that only may be is never that.
T? knownOnTheLoan<T>(T? logged) => logged == null || mayBeOnTheLoan(logged) ? null : logged;
