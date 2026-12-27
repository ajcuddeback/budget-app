/// Whether "Also record it against {debt}" starts ticked: the one rule every place a bill can be
/// marked paid uses (Bills, Use a transaction, the weekly check-in), so the same bill is never paid
/// down from one screen and not from another (#176).
///
/// Ticked whenever the bill pays a debt, unless a payment was already logged on that debt in the
/// bill's month: that one may be this very payment, so the person decides.
bool debtBoxTicked({required bool offered, required Object? loggedThisMonth}) =>
    offered && loggedThisMonth == null;
