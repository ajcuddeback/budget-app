package com.budgetowl.common;

/**
 * The registry of error codes. <b>A code is part of the API contract</b>
 * (docs/guides/api-style.md): the client renders the sentence from the code and its params, so
 * renaming one is a breaking change and shipping a translation must not need a backend release.
 *
 * <p>{@code title} is an English, developer-facing fallback for logs — never the string a user
 * sees.
 *
 * <p>Several codes are deliberately vague. {@link #AUTHENTICATION_FAILED} covers an unknown email
 * and a wrong password because telling them apart is a user-enumeration oracle, and {@link
 * #INVITATION_UNUSABLE} covers expired, revoked, already-used and never-existed because otherwise a
 * link's history is disclosed to whoever holds it.
 */
public enum ErrorCode {
    VALIDATION_FAILED("validation-failed", 400, "Validation failed"),
    MALFORMED_REQUEST("malformed-request", 400, "Malformed request"),
    PASSWORD_UNACCEPTABLE("password-unacceptable", 400, "Password unacceptable"),

    /** Unknown email and wrong password are the same answer, on purpose. */
    AUTHENTICATION_FAILED("authentication-failed", 401, "Authentication failed"),
    NOT_AUTHENTICATED("not-authenticated", 401, "Not authenticated"),

    FORBIDDEN("forbidden", 403, "Forbidden"),
    NOT_A_MEMBER("not-a-member", 403, "Not a member of this household"),
    OWNER_ONLY("owner-only", 403, "Only an owner may do this"),
    READ_ONLY_ROLE("read-only-role", 403, "This role may not write"),
    OWN_ROLE_UNCHANGEABLE("own-role-unchangeable", 403, "Nobody may change their own role"),
    CSRF_TOKEN_REQUIRED("csrf-token-required", 403, "CSRF token missing or invalid"),
    CURRENT_PASSWORD_INCORRECT("current-password-incorrect", 403, "Current password incorrect"),

    /**
     * The caller is not the instance administrator (ADR-0029).
     *
     * <p>A {@code 403} rather than a {@code 404}, unlike another household's row: the instance's
     * existence is not a secret from the people signed in to it, and "you are not the
     * administrator" is a different fact from "this does not exist". It is also not {@link
     * #OWNER_ONLY} — administrator governs the instance, {@code OWNER} governs the money, and an
     * {@code OWNER} is refused here like anyone else.
     */
    NOT_INSTANCE_ADMIN("not-instance-admin", 403, "Only the instance administrator may do this"),

    NOT_FOUND("not-found", 404, "Not found"),
    /** Expired, revoked, already used, or never existed — one answer for all four. */
    INVITATION_UNUSABLE("invitation-unusable", 404, "This invitation cannot be used"),

    SETUP_ALREADY_COMPLETE("setup-already-complete", 409, "Setup has already been completed"),
    INVITATION_REFUSED("invitation-refused", 409, "This invitation cannot be created"),
    INVITATION_REQUIRES_SIGN_OUT(
            "invitation-requires-sign-out", 409, "Sign out before accepting an invitation"),
    LAST_OWNER("last-owner", 409, "A household must keep at least one owner"),

    /**
     * Changing an account's currency once it has a transaction would silently reinterpret every
     * amount already recorded — the figures do not move, so £100 becomes €100 and nothing admits
     * it. Refused rather than applied, and never a silent no-op.
     */
    ACCOUNT_CURRENCY_IMMUTABLE(
            "account-currency-immutable", 409, "This account's currency can no longer be changed"),

    /** Deleting an account with transactions would destroy financial history. Archive instead. */
    ACCOUNT_NOT_EMPTY("account-not-empty", 409, "This account still has transactions"),

    /** A linked account is the owner's to unlink before anybody deletes it (bank connections). */
    ACCOUNT_BANK_LINKED("account-bank-linked", 409, "Unlink this account from the bank first"),

    /**
     * An account that has been retired takes no new transactions. Un-archive it to record against
     * it again — which is a deliberate act, rather than an archived account quietly accepting money
     * and disappearing from the list it would have appeared in.
     */
    ACCOUNT_ARCHIVED("account-archived", 409, "This account is archived"),

    /**
     * Two categories with the same name at the same level are a data-entry mistake, not a choice:
     * nothing downstream could tell the user which "Groceries" a transaction is filed under.
     * Enforced by {@code ux_categories_household_parent_name} as well as checked here.
     */
    CATEGORY_NAME_TAKEN("category-name-taken", 409, "A category with this name already exists"),

    /**
     * The category hierarchy is two levels (docs/domain/model.md). Reported for a parent that is
     * itself a child, and for moving a category that has children of its own.
     */
    CATEGORY_DEPTH_EXCEEDED(
            "category-depth-exceeded", 409, "Categories can only be nested two levels deep"),

    /**
     * A household is capped at {@code CategoryService.MAXIMUM_PER_HOUSEHOLD} categories, which is
     * the API's maximum page size — so the whole tree always fits in one response and a picker
     * never has to page. A household that wants more has a different problem.
     */
    CATEGORY_LIMIT_REACHED("category-limit-reached", 409, "This household has too many categories"),

    /**
     * A category's kind is fixed at creation. Re-kinding one in use would reinterpret every
     * transaction already filed under it, turning a year of salary into a year of spending.
     */
    CATEGORY_KIND_IMMUTABLE("category-kind-immutable", 409, "A category's kind cannot be changed"),

    /**
     * Two envelopes with the same name in the same month are a data-entry mistake. The same name in
     * two different months is two different decisions, and both must exist.
     */
    ENVELOPE_NAME_TAKEN("envelope-name-taken", 409, "An envelope with this name already exists"),

    /**
     * An archived envelope takes no new entries. It is kept so its log still reads correctly, not
     * so spending can keep being filed against a plan somebody retired.
     */
    ENVELOPE_ARCHIVED("envelope-archived", 409, "This envelope is archived"),

    /**
     * A transaction in an envelope cannot move to a month in which the envelope has no copy. The
     * entry would stay behind in the old month, counting spending the transaction no longer dates
     * there. Params: {@code envelope} (its name) and {@code period} ({@code 2026-11}).
     */
    ENVELOPE_MISSING_IN_MONTH(
            "envelope-missing-in-month", 409, "This envelope has no copy in that month"),

    /**
     * At most 100 envelopes repeat every month at once (ADR-0051): each one can be copied into
     * every month a read reaches, so the count bounds what one read writes.
     */
    ENVELOPE_LIMIT_REACHED(
            "envelope-limit-reached", 409, "This household has too many repeating envelopes"),

    /** A repeat is stopped from this month or a later one. Past months are never changed. */
    ENVELOPE_PERIOD_PAST(
            "envelope-period-past", 422, "A repeat can only stop from the current month"),

    /**
     * A transaction may be attached to at most one envelope entry, ever (ADR-0031). The same
     * purchase counted in two envelopes would overstate spending in both and understate what is
     * left in each — and both figures would still look plausible.
     */
    TRANSACTION_ALREADY_IN_ENVELOPE(
            "transaction-already-in-envelope", 409, "This transaction is already in an envelope"),

    /**
     * Two bills with the same name are a data-entry mistake: nothing downstream could tell the user
     * which "Council tax" an occurrence belongs to.
     */
    BILL_NAME_TAKEN("bill-name-taken", 409, "A bill with this name already exists"),

    /**
     * A retired bill projects no occurrences and takes no new records. It is kept so the periods
     * somebody already settled still read correctly — not so a plan nobody has any more can keep
     * being ticked off.
     */
    BILL_INACTIVE("bill-inactive", 409, "This bill is retired"),

    /**
     * The payment's transaction is not the bill's alone — a check-in's charge, or one half of a
     * transfer — so the payment cannot move it to another account, and a transfer half cannot be
     * re-stated either. Writing a second transaction instead would count the payment twice.
     */
    BILL_PAYMENT_LINKED(
            "bill-payment-linked", 409, "This payment's transaction is not the bill's alone"),

    /**
     * A bill payment recorded this transaction ("Paid from"), so it is that bill's. Undoing the
     * payment deletes it, and an envelope entry left behind would go on counting it.
     */
    TRANSACTION_RECORDED_BY_BILL(
            "transaction-recorded-by-bill", 409, "A bill payment recorded this transaction"),

    /**
     * Something in the plan already owns this transaction (an envelope entry, a bill, a debt
     * payment, a goal contribution, a paycheck or an asset sale), so attaching it to a bill or a
     * paycheck by hand would count the same money twice (#112, ADR-0045). Detach it first.
     */
    TRANSACTION_ALREADY_PLANNED(
            "transaction-already-planned",
            409,
            "Something in the plan already owns this transaction"),

    /**
     * The transaction cannot be attached to what was named: half of a transfer, in another currency
     * from the household's, or money in for a bill and money out for a paycheck. {@code
     * params.reason} is {@code TRANSFER}, {@code FOREIGN_CURRENCY} or {@code WRONG_DIRECTION}
     * (#112).
     */
    PLAN_LINK_NOT_APPLICABLE(
            "plan-link-not-applicable", 422, "This transaction cannot be attached to that"),

    /**
     * A client that asked for it (the occurrence {@code PUT}'s {@code requireTransaction}) tried to
     * mark a bill paid with nothing behind it: no {@code paidFromAccountId} to record the payment
     * and no {@code transactionId} to link one, and the occurrence has none already. Marking paid
     * always records or links (#115); a client that does not send the flag keeps the old bare tick.
     */
    BILL_PAID_NEEDS_TRANSACTION(
            "bill-paid-needs-transaction",
            422,
            "Marking a bill paid records a payment or links a transaction"),

    /**
     * The paycheck twin of {@link #BILL_PAID_NEEDS_TRANSACTION}: {@code requireDeposit} was sent
     * and the paycheck would be received with no deposit recorded or linked (#115).
     */
    PAYCHECK_NEEDS_DEPOSIT(
            "paycheck-needs-deposit",
            422,
            "Receiving a paycheck records a deposit or links a transaction"),

    /**
     * A paycheck's receipt recorded this transaction ("Record the deposit"), so it is that
     * paycheck's. Undoing the receipt deletes it, and a goal contribution, debt payment or envelope
     * entry attached to it would go on counting money nothing records (#87).
     */
    TRANSACTION_RECORDED_BY_INCOME(
            "transaction-recorded-by-income", 409, "A paycheck recorded this transaction"),

    /**
     * A paycheck's deposit is not the paycheck's alone — a transaction it was merely linked to, or
     * one half of a transfer — so recording the deposit would write a second one and count the
     * paycheck twice. Undo the receipt first (#87).
     */
    INCOME_DEPOSIT_LINKED(
            "income-deposit-linked", 409, "This paycheck's deposit is not the paycheck's alone"),

    /**
     * "Use this bank deposit instead" (0.10.2): the deposit a paycheck's receipt recorded cannot be
     * removed for the bank's row, because the bank or a statement already had its say on it, a
     * person gave it details of their own, or it is half of a transfer. {@code params.reason} is
     * {@code RECONCILED}, {@code FROM_BANK}, {@code EDITED} or {@code TRANSFER}; nothing changes.
     */
    DEPOSIT_NOT_REPLACEABLE(
            "deposit-not-replaceable", 409, "This paycheck's recorded deposit can't be replaced"),

    /**
     * A debt payment recorded this transaction ("Paid from", with the payment recorded), so it is
     * that payment's. Deleting the payment deletes it, and a plan item attached to it would go on
     * counting money nothing records (#88).
     */
    TRANSACTION_RECORDED_BY_DEBT_PAYMENT(
            "transaction-recorded-by-debt-payment",
            409,
            "A debt payment recorded this transaction"),

    /**
     * A goal contribution recorded this transaction (a transfer from "From", or the money a
     * withdrawal's "Into" put back), so it is that contribution's (#89).
     */
    TRANSACTION_RECORDED_BY_GOAL(
            "transaction-recorded-by-goal", 409, "A goal contribution recorded this transaction"),

    /**
     * A debt payment names this row as its money (#170): its amount, its sign and its month are the
     * payment's, so they change only once the payment is removed.
     */
    TRANSACTION_PAYS_A_DEBT(
            "transaction-pays-a-debt", 409, "A debt payment counts this transaction"),

    /**
     * The debt's bill already paid it down this month, by the bank's row or a Mark paid (#176
     * review, M1): a second payment logged on the debt by hand would pay it down twice. The
     * response's {@code params} carry that payment's {@code amount} and {@code paidDate}; the
     * request is accepted again with {@code confirmSecondPayment: true}.
     */
    DEBT_ALREADY_PAID_THIS_MONTH(
            "debt-already-paid-this-month",
            409,
            "This debt's bill already recorded a payment in that month"),

    /**
     * A row whose debt payment counts toward a planned extra cannot move to another month from the
     * ledger (#176): the planned extra is that month's. The payment's own date, on the debt's page,
     * can move, and lets the planned extra go.
     */
    TRANSACTION_COUNTS_TOWARD_A_PLANNED_EXTRA(
            "transaction-counts-toward-a-planned-extra",
            409,
            "A debt payment from this transaction counts toward a month's planned extra"),

    /**
     * A debt payment's transaction is not the payment's alone — reconciled, matched to a statement
     * line, or now half of a transfer — so an edit of the payment would rewrite the bank's word.
     * Delete the payment first (#88).
     */
    DEBT_PAYMENT_TRANSACTION_LINKED(
            "debt-payment-transaction-linked",
            409,
            "This debt payment's transaction is not the payment's alone"),

    /**
     * A bill payment's transaction is reconciled, matched to a statement line, or half of a
     * transfer, so undoing the payment would delete the bank's word (#92).
     */
    BILL_PAYMENT_TRANSACTION_LINKED(
            "bill-payment-transaction-linked",
            409,
            "This payment's transaction is reconciled or matched to a statement"),

    /** The same for an envelope entry ("Paid with") that is undone or removed (#92). */
    ENVELOPE_ENTRY_TRANSACTION_LINKED(
            "envelope-entry-transaction-linked",
            409,
            "This entry's transaction is reconciled or matched to a statement"),

    /**
     * A one-time item that was received or paid cannot move its date, which would strand the record
     * and let the new date be marked again (#104).
     */
    ONE_TIME_ALREADY_SETTLED(
            "one-time-already-settled",
            409,
            "This one-time item is already received or paid; undo it first"),

    /**
     * A goal withdrawal's recorded deposit or transfer is reconciled or matched to a statement
     * line, so removing the contribution would delete the bank's word. Delete the transaction from
     * the ledger yourself first (#89).
     */
    GOAL_CONTRIBUTION_TRANSACTION_LINKED(
            "goal-contribution-transaction-linked",
            409,
            "This contribution's transaction is reconciled or matched to a statement"),

    /**
     * A cash back's recorded row is reconciled or matched to a statement line, so undoing the cash
     * back would delete the bank's word (#148). Delete the row from the ledger yourself.
     */
    CASH_BACK_TRANSACTION_LINKED(
            "cash-back-transaction-linked",
            409,
            "This cash back's transaction is reconciled or matched to a statement"),

    /**
     * A card that has cash back recorded cannot become another type of account: its cash back would
     * belong to an account that is not a card (#148). Undo the cash back first.
     */
    ACCOUNT_HAS_CASH_BACK(
            "account-has-cash-back", 409, "This card has cash back recorded, so it stays a card"),

    /**
     * Undoing money moved to or from an investment would delete the ledger row it recorded, and the
     * row is reconciled or matched to a statement line (#161). Delete the row from the ledger
     * yourself, which takes the move with it.
     */
    INVESTMENT_MOVE_SETTLED(
            "investment-move-settled",
            409,
            "This move's transaction is reconciled or matched to a statement"),

    /**
     * The bank's row for this money is already filed to this investment (#161), by a rule or by
     * hand, so recording it again would count it twice. Params: {@code date}, the bank row's day.
     */
    INVESTMENT_MOVE_ALREADY_FILED(
            "investment-move-already-filed",
            409,
            "The bank's row for this money is already filed to this investment"),

    /** Two income sources with the same name, for the reason {@link #BILL_NAME_TAKEN} gives. */
    INCOME_NAME_TAKEN("income-name-taken", 409, "An income source with this name already exists"),

    /**
     * A start or end date that would leave a received paycheck outside the source's dates. The
     * receipt would pair with another pay date and the month would count one paycheck too few.
     * {@code params.payDate} is the receipt's date and {@code params.field} the date refused.
     */
    INCOME_RECEIPT_OUTSIDE_DATES(
            "income-receipt-outside-dates", 409, "A received paycheck falls outside these dates"),

    /**
     * An {@code amount} with no {@code payKind} against hourly pay: an app that predates hourly pay
     * would replace the hourly terms with a fixed amount without knowing they were there.
     */
    INCOME_PAY_KIND_REQUIRED("income-pay-kind-required", 409, "Update the app to change this pay"),

    /**
     * The first row of a bill's or debt's terms has no date and has always applied (ADR-0056).
     * Removing it would leave dates and months with no terms at all, so it is refused; a change
     * from a date is how its figures are superseded.
     */
    TERMS_FIRST_ROW_REQUIRED(
            "terms-first-row-required", 409, "The first terms have always applied and stay"),

    /**
     * A transfer is a pair and is changed as one (ADR-0033). Editing or deleting a single leg would
     * leave money that left one account and arrived nowhere, or — worse, because nothing downstream
     * would notice — a same-currency pair whose two halves no longer agree.
     */
    TRANSFER_LEG_NOT_SEPARATE("transfer-leg-not-separate", 409, "This is one half of a transfer"),

    /**
     * Password login cannot be turned off yet, because no {@code OWNER} has proved the other route
     * works (security-model.md, {@code ck_instance_settings_password_login_lockout}).
     *
     * <p>"Disable password login, then discover the OIDC config is wrong" locks the operator out of
     * their own financial records on their own hardware, with no support desk to call. The database
     * refuses it; this code is how the console explains it instead of showing a 500.
     */
    PASSWORD_LOGIN_LOCKED("password-login-locked", 409, "Password login cannot be turned off yet"),

    /**
     * A planned extra can only be set for the current month or a later one (ADR-0057). A past month
     * is history: its logged payments already moved the balance, so a row there would count for
     * nothing.
     */
    PLANNED_EXTRA_MONTH_PAST(
            "planned-extra-month-past", 422, "A planned extra needs this month or a later one"),

    /**
     * A planned extra for a debt is more than the plan can still pay that debt in its month (#128),
     * or a Let-the-plan-decide row is more than the plan's ladder owes in total then. {@code
     * params} carry {@code field} ({@code amount}), {@code maximum} (a money string, zero for a
     * debt already cleared by then) and {@code month}. Only writes are checked; rows already over
     * the cap stay.
     */
    PLANNED_EXTRA_OVER_BALANCE(
            "planned-extra-over-balance",
            422,
            "A planned extra cannot be more than the plan says is owed that month"),

    /**
     * A payment's link to a planned extra is refused (ADR-0057). {@code params.reason} says why:
     * {@code month-differs} (the payment is dated in another month than the row), {@code
     * other-debt} (the row is for a different debt), {@code currency-differs} (a
     * Let-the-plan-decide row is in the base currency and the debt is not), {@code
     * part-exceeds-payment} or {@code exceeds-planned-extra} (the parts linked to the row would be
     * more than its amount).
     */
    PLANNED_EXTRA_LINK_INVALID(
            "planned-extra-link-invalid", 422, "This payment cannot fulfil that planned extra"),

    /**
     * A planned extra with payments linked to it cannot move to another month or debt, and cannot
     * be lowered below what is already paid against it (ADR-0057). {@code params.reason} is {@code
     * has-payments} or {@code below-paid}.
     */
    PLANNED_EXTRA_HAS_PAYMENTS(
            "planned-extra-has-payments", 422, "Payments are already linked to this planned extra"),

    /**
     * Pointing a planned extra at a debt in another currency needs the amount said again: the old
     * figure was in the old currency and is never silently reread in the new one.
     */
    PLANNED_EXTRA_AMOUNT_REQUIRED(
            "planned-extra-amount-required", 422, "Say the amount again in the new currency"),

    /**
     * A household is capped at {@code PlannedExtraService.MAXIMUM_PER_HOUSEHOLD} planned extras.
     * Not tidiness: the plan reads them on every projection, so an unbounded number turns a loop of
     * cheap writes into an expensive read.
     */
    PLANNED_EXTRA_LIMIT_REACHED(
            "planned-extra-limit-reached", 409, "This household has too many planned extras"),

    /**
     * A household is capped at {@code DebtService.MAXIMUM_PER_HOUSEHOLD} debts.
     *
     * <p>Not a tidiness rule: {@code GET /api/debt-plan} projects <b>both</b> strategies over every
     * debt, so an unbounded number of debts turns a loop of cheap {@code POST}s into an expensive
     * {@code GET} (docs/features/debt-plan.md, Security considerations).
     */
    DEBT_LIMIT_REACHED("debt-limit-reached", 409, "This household has too many debts"),

    /**
     * A debt is capped at {@code DebtPastBalanceService.MAXIMUM_PER_DEBT} old statements. Every one
     * is read on each rebuild of the household's history, so an unbounded number would turn a loop
     * of cheap {@code POST}s into an expensive rebuild.
     */
    PAST_BALANCE_LIMIT_REACHED(
            "past-balance-limit-reached", 409, "This debt has too many old statements"),

    /**
     * A debt whose balance has reached zero takes no new payments and no new terms. Confirming a
     * balance is the way back — a correction reopens it, which is why that one route is allowed.
     */
    DEBT_PAID_OFF("debt-paid-off", 409, "This debt is paid off"),

    /**
     * A card in the debt plan takes its balance from the card's ledger, so it is paid from the
     * card's page. A debt payment, a statement figure, another account or a bill would be a second
     * record of what the ledger already says (docs/features/money-flow.md).
     */
    DEBT_BALANCE_FROM_ACCOUNT(
            "debt-balance-from-account", 409, "This debt's balance comes from its card"),

    /** A card is in the debt plan at most once. */
    CARD_IN_DEBT_PLAN("card-in-debt-plan", 409, "This card is already in the debt plan"),

    /**
     * A card item that a payment paid, in full or in part, keeps the amount and standing it was
     * paid at and cannot be deleted. Undoing the payment is the way back.
     */
    CARD_ITEM_PAID("card-item-paid", 409, "A payment has paid this card item"),

    /**
     * A card payment that paid card items cannot be split, moved, or re-stated below what it paid:
     * its items would be paid by nothing. Deleting it is the undo.
     */
    CARD_PAYMENT_ALLOCATED("card-payment-allocated", 409, "This payment has paid card items"),

    /**
     * A debt payment that a card payment logged is changed only by undoing the card payment (the
     * transfer): editing or deleting it alone would leave the two disagreeing (ADR-0058).
     */
    CARD_PAYMENT_HAS_EFFECTS(
            "card-payment-has-effects",
            409,
            "This card payment logged a debt payment or marked a bill paid"),

    /**
     * A card is tracked by one debt at a time: its own ledger (Add to debt plan) or a manually
     * tracked debt held at it, never both, or a payment would be counted twice (ADR-0058).
     */
    CARD_HAS_DEBT("card-has-debt", 409, "This card is already tracked by a debt"),

    /**
     * An archived debt is out of the plan; Follow the linked card converts a debt in it. Put it
     * back first (ADR-0092).
     */
    DEBT_ARCHIVED("debt-archived", 409, "This debt is archived"),

    /**
     * A hand-kept debt and the card-backed debt that took it over (Follow the linked card) are
     * never both in the plan: the card would be counted twice (ADR-0092). Remove one first.
     */
    DEBT_FOLLOWS_CARD(
            "debt-follows-card", 409, "This debt and the card that took it over are both open"),

    DEBT_PAYMENT_FROM_CARD(
            "debt-payment-from-card", 409, "This payment was logged by a card payment"),

    /**
     * A household is capped at {@code GoalService.MAXIMUM_PER_HOUSEHOLD} goals, and a goal at
     * {@code GoalService.MAXIMUM_CONTRIBUTIONS_PER_GOAL} contributions.
     *
     * <p>A cost control, not a tidiness rule: every {@code GET /api/goals} and every period summary
     * projects every goal, so unbounded cheap writes would become an expensive read
     * (docs/features/goals.md, threat model attack 6).
     */
    GOAL_LIMIT_REACHED("goal-limit-reached", 409, "This household has too many goals"),

    /**
     * Two unarchived goals with the same name, compared case-insensitively. The check-in's "put the
     * surplus in Holiday" and Owl's "Japan trip" name a goal, and could not tell two apart.
     */
    GOAL_NAME_TAKEN("goal-name-taken", 409, "A goal with this name already exists"),

    /**
     * An archived goal takes no new contributions and no plan changes. Its history still reads.
     * Un-archiving it is the deliberate way back, as for an envelope.
     */
    GOAL_ARCHIVED("goal-archived", 409, "This goal is archived"),

    /**
     * The monthly plan changes from the current month forwards, never backwards. Setting a step in
     * a past month would rewrite what that month's left-over figure already said; a correction to
     * what happened then is a contribution, not a plan.
     */
    GOAL_PLAN_PERIOD_PAST(
            "goal-plan-period-past", 422, "The plan can only change from the current month"),

    /**
     * A plan change may start at most {@code GoalService.MAXIMUM_PLAN_LEAD_MONTHS} ahead. Without
     * it a plan could be chained out to year 9999, one step a month, and every read loads them all.
     */
    GOAL_PLAN_PERIOD_TOO_FAR(
            "goal-plan-period-too-far", 422, "The plan can only change up to two years ahead"),

    /**
     * A goal kept in an account is in that account's currency. Linking one in another currency
     * would leave the goal page showing two figures in two units side by side as if comparable.
     */
    GOAL_CURRENCY_MISMATCH(
            "goal-currency-mismatch", 422, "This account is in a different currency"),

    /**
     * A household is capped at {@code AssetService.MAXIMUM_PER_HOUSEHOLD} assets, and an asset at
     * {@code AssetService.MAXIMUM_VALUES_PER_ASSET} recorded values. A cost control: net worth and
     * its trend read every asset and every value.
     */
    ASSET_LIMIT_REACHED("asset-limit-reached", 409, "This household has too many assets"),

    /**
     * The debt already secures another asset. A loan counted against two homes would show equity
     * that does not exist in one of them.
     */
    ASSET_DEBT_TAKEN("asset-debt-taken", 409, "This debt already secures another asset"),

    /**
     * A holding can follow the spot price only while the instance administrator has live metal
     * prices switched on (ADR-0050). A manual value is always available.
     */
    METAL_PRICES_OFF("metal-prices-off", 422, "Live metal prices are switched off"),

    /**
     * A home can start following the house price index only while the instance administrator has it
     * switched on (ADR-0072). A typed value is always available.
     */
    HOUSE_PRICE_INDEX_OFF("house-price-index-off", 422, "The house price index is switched off"),

    /**
     * The stored house price index does not cover the area asked for, or not back to the quarter of
     * the home's value. Params: {@code field} ({@code indexPlaceId} or {@code valueAsOf}).
     */
    HOUSE_PRICE_INDEX_NO_DATA(
            "house-price-index-no-data",
            422,
            "The house price index has no figures for this area and date"),

    /**
     * The value a home would start following the index from is older than a value the household
     * already typed. A typed value always wins, so the newest one is the start. Params: {@code
     * field} ({@code valueAsOf}) and {@code date}, the newest typed value's day.
     */
    HOUSE_PRICE_INDEX_NOT_NEWEST(
            "house-price-index-not-newest", 422, "A newer value is already recorded"),

    /**
     * An estimate from the house price index cannot be deleted while the home follows it: the next
     * refresh would only write it back (ADR-0072). Stop following the index first.
     */
    ASSET_VALUE_ESTIMATED(
            "asset-value-estimated", 409, "This value is an estimate from the house price index"),

    /**
     * A Bought or Sold entry, added or deleted, would take a metal holding below zero on some date
     * (#80): selling what had not been bought yet, or removing a purchase a later sale relies on.
     * Params: {@code field} ({@code quantity}), {@code date}, the first date it would go negative,
     * and {@code short}, how much it would be below zero then, in the holding's unit (#90).
     */
    METAL_QUANTITY_NEGATIVE(
            "metal-quantity-negative", 400, "A holding cannot go below zero on any date"),

    /**
     * The last value entry of an asset cannot be deleted (#102): an asset is always worth what its
     * latest entry says, so it keeps at least one. Delete the asset to remove its history.
     */
    ASSET_VALUE_LAST("asset-value-last", 409, "An asset keeps at least one value"),

    /**
     * A whole sale of a home, vehicle or other asset that is already sold (#103). Undo the sale
     * first.
     */
    ASSET_ALREADY_SOLD("asset-already-sold", 409, "This asset is already sold"),

    /** Undo of a whole sale on an asset with no sale on record (#103). */
    ASSET_NOT_SOLD("asset-not-sold", 409, "This asset is not sold"),

    /**
     * Undoing a sale would delete the money-in transaction it recorded, but the bank has had its
     * say in it: it is reconciled or matched to a statement line (#103). Delete the transaction
     * from the ledger yourself, which says what you mean.
     */
    ASSET_SALE_SETTLED("asset-sale-settled", 409, "This sale's deposit is matched to the bank"),

    /** The same for a purchase's money-out transaction (#103). */
    ASSET_PURCHASE_SETTLED(
            "asset-purchase-settled", 409, "This purchase's payment is matched to the bank"),

    /**
     * A metal holding is valued by its quantity and the spot price, never by typed value entries
     * (#102). Its history is its Bought and Sold entries.
     */
    ASSET_VALUE_ENTRIES_NOT_FOR_METALS(
            "asset-value-entries-not-for-metals",
            400,
            "A metal holding has Bought and Sold entries, not value entries"),

    /**
     * A Bought or Sold entry, added or deleted, would take an investment position below zero on
     * some date (#99), as {@link #METAL_QUANTITY_NEGATIVE} for a metal. Params: {@code field}
     * ({@code quantity}), {@code date} and {@code short}, in shares (or the currency, for cash).
     */
    INVESTMENT_QUANTITY_NEGATIVE(
            "investment-quantity-negative", 400, "A position cannot go below zero on any date"),

    /** An investment already holds this ticker, or already has its cash line (#99). */
    INVESTMENT_POSITION_EXISTS(
            "investment-position-exists", 409, "This investment already holds that"),

    /**
     * An investment linked to a bank is valued by the bank (#99, rule 32a): it cannot be switched
     * to its holdings while the link stands. Its positions still say what it holds.
     */
    INVESTMENT_BANK_VALUED("investment-bank-valued", 409, "This investment is valued by its bank"),

    /**
     * A write would make one investment worth more than {@code InvestmentBook.MAXIMUM_VALUE} on
     * some day (#99): refused so net worth cannot overflow its column.
     */
    INVESTMENT_VALUE_TOO_LARGE(
            "investment-value-too-large", 400, "An investment is worth at most a trillion"),

    /**
     * Investment prices cannot be switched on without the self-hoster's own key in {@code
     * BUDGETOWL_SECURITY_PRICES_API_KEY} (ADR-0071).
     */
    SECURITY_PRICES_NO_KEY(
            "security-prices-no-key", 422, "Investment prices need an API key on the server"),

    /** VIN lookup is switched off on this instance (ADR-0073). */
    VIN_LOOKUP_OFF("vin-lookup-off", 422, "VIN lookup is switched off"),

    /** The decoder answered, but knew nothing about this VIN. */
    VIN_NOT_DECODED("vin-not-decoded", 422, "The VIN could not be decoded"),

    /** The decoder could not be reached, was slow, or answered with something unreadable. */
    VIN_LOOKUP_UNAVAILABLE("vin-lookup-unavailable", 502, "The VIN lookup service is unavailable"),
    /**
     * The instance administrator has not turned calendar links on, so none can be made (ADR-0075).
     * The feed route itself never says this: it answers a plain {@code 404}.
     */
    CALENDAR_FEEDS_OFF(
            "calendar-feeds-off", 409, "Calendar links are not turned on for this server"),

    /** Notifications need the instance key that seals each destination (ADR-0074). */
    NOTIFICATIONS_NO_KEY(
            "notifications-no-key", 422, "Notifications need the instance key on the server"),

    /** The administrator has not switched notifications on (ADR-0074). */
    NOTIFICATIONS_OFF("notifications-off", 422, "Notifications are switched off on this server"),

    /**
     * A notification destination that is not accepted: its scheme, host, port or shape, an ntfy
     * topic or token (docs/features/notifications.md rule 6). Params: {@code field}. The value is
     * never repeated.
     */
    NOTIFICATION_DESTINATION_INVALID(
            "notification-destination-invalid", 400, "That destination is not accepted"),

    /** A test, or a change that needs one, with no destination saved. */
    NOTIFICATION_DESTINATION_MISSING(
            "notification-destination-missing", 409, "No notification destination is saved"),

    /** {@code keepToken} with a server on a different host or port (rule 8). */
    NOTIFICATION_TOKEN_HOST_CHANGED(
            "notification-token-host-changed",
            422,
            "A saved token is kept only for the same server"),

    /** Optimistic lock conflict: somebody else saved first and the caller's copy is stale. */
    STALE_VERSION("stale-version", 409, "This record changed while you were editing it"),

    CONFLICT("conflict", 409, "Conflict"),

    /**
     * Another change to the same record is still in progress, or two changes deadlocked and this
     * one was chosen to give way. Nothing was written; the same request can simply be sent again.
     */
    RECORD_BUSY("record-busy", 409, "Someone else is changing this right now"),

    /**
     * A download of the stored log is already running on this instance (docs/features/logs.md): one
     * at a time, so a burst of downloads cannot hold the database or the heap. Try again.
     */
    LOG_EXPORT_BUSY("log-export-busy", 409, "Another download of the logs is still running"),

    /**
     * The {@code Idempotency-Key} header is not 8 to 128 characters of {@code A-Za-z0-9_-}, or it
     * was sent more than once (ADR-0063). Nothing was written.
     */
    IDEMPOTENCY_KEY_INVALID("idempotency-key-invalid", 400, "The Idempotency-Key is not valid"),

    /**
     * The same {@code Idempotency-Key} was sent with a different request (ADR-0063). A {@code 422}:
     * the key is well-formed, but reusing it for something else is a client defect that must not be
     * answered with the first request's response. Nothing was written.
     */
    IDEMPOTENCY_KEY_REUSED(
            "idempotency-key-reused",
            422,
            "This Idempotency-Key was already used for a different request"),

    /**
     * A request that carries an {@code Idempotency-Key} has a body too large to fingerprint
     * (ADR-0063). Money-recording bodies are a few hundred bytes; this bounds what the server will
     * buffer for one. Refused rather than sent through unprotected.
     */
    IDEMPOTENCY_BODY_TOO_LARGE(
            "idempotency-body-too-large",
            413,
            "The request body is too large to be retried safely"),

    /**
     * All three of {@code apr}, {@code payment} and the horizon were entered.
     *
     * <p>One equation among four quantities has three degrees of freedom, so a third entered value
     * over-determines it. A {@code 422} naming the fields rather than silently dropping one: a
     * number the household typed must never be quietly replaced by a computed one. The client is
     * what releases a field (docs/features/debt-plan.md).
     */
    TERMS_OVER_DETERMINED("terms-over-determined", 422, "These terms over-determine the equation"),

    /**
     * There is no answer: a horizon the balance cannot reach at any non-negative rate, a payment
     * that clears it at every rate, a payoff month in the past, or a search that hit one of the
     * solver's caps. The cap being reachable is the point — it is what keeps one request bounded.
     *
     * <p><b>Not</b> the same as {@code never-clears}, which is a reason reported beside a null
     * projection on terms that were accepted and stored.
     */
    TERMS_UNSOLVABLE("terms-unsolvable", 422, "These terms have no solution"),

    /**
     * A report's {@code from} is after its {@code to}, or the range (or the one before it, which
     * spending by category compares against) reaches before year 1. Both ends were well-formed
     * months, so this is a {@code 422} rather than a {@code 400}.
     */
    REPORT_RANGE_INVALID("report-range-invalid", 422, "This report range is not a range"),

    /**
     * A report range longer than {@code ReportRange.MAXIMUM_MONTHS}, which is in {@code params} as
     * {@code maximumMonths}. A threat-model control, not a display preference: it bounds the scan
     * and the response, which carry no pagination (docs/features/reporting.md, attack 4).
     */
    REPORT_RANGE_TOO_LONG("report-range-too-long", 422, "This report range is too long"),

    // --------------------------------------------------------------- file import (slice 12)
    // docs/features/file-import.md, "Error codes". Every refusal of a file carries a code and,
    // for import-file-malformed, a params.reason from a FIXED list — never text from a parser
    // exception, which quotes the bytes it choked on.

    /** Over the 5 MiB cap, at nginx, at the request filter or after decoding. */
    IMPORT_FILE_TOO_LARGE("import-file-too-large", 413, "The file is too large"),

    /**
     * A {@code Content-Encoding} other than {@code identity}. A compressed body decompresses to a
     * size nothing counted, so it is refused rather than inflated.
     */
    IMPORT_CONTENT_ENCODING_REFUSED(
            "import-content-encoding-refused", 415, "Compressed request bodies are not accepted"),

    IMPORT_FILE_EMPTY("import-file-empty", 400, "The file is empty"),

    /** A structural refusal. {@code params.reason} names which, from a fixed list. */
    IMPORT_FILE_MALFORMED("import-file-malformed", 400, "The file could not be read"),

    /** The declared format is not what the bytes are. The server never guesses instead. */
    IMPORT_FORMAT_MISMATCH("import-format-mismatch", 400, "The file is not in the declared format"),

    IMPORT_ENCODING_UNSUPPORTED(
            "import-encoding-unsupported", 422, "The file's character set is not supported"),

    /** One statement for one account per file. */
    IMPORT_MULTIPLE_ACCOUNTS(
            "import-multiple-accounts", 422, "The file holds more than one account's statement"),

    IMPORT_CURRENCY_MISMATCH(
            "import-currency-mismatch", 422, "The file is in a different currency"),

    /** Over the line or record cap. The whole file is refused, never truncated. */
    IMPORT_TOO_MANY_ROWS("import-too-many-rows", 422, "The file has too many rows"),

    /** The parse deadline passed. */
    IMPORT_FILE_TOO_COMPLEX("import-file-too-complex", 422, "The file took too long to read"),

    /**
     * The commit's digest is not the preview's — the ledger or the file changed in between, or a
     * concurrent commit won the unique index. Nothing was written.
     */
    IMPORT_PREVIEW_STALE("import-preview-stale", 409, "The preview is out of date"),

    /**
     * Undoing an import would take back a card payment that was changed since the import made it
     * (file-import.md rule 13): somebody added a card item allocation to it.
     */
    IMPORT_UNDO_BLOCKED(
            "import-undo-blocked", 409, "A card payment this import made was changed since"),

    /**
     * Two rows that cannot be one transfer (file-import.md rule 12). {@code params.reason} is
     * {@code same-account}, {@code same-sign} or {@code amounts-differ}.
     */
    TRANSFER_PAIR_MISMATCH("transfer-pair-mismatch", 422, "These two rows cannot be one transfer"),

    /**
     * One of two rows being paired is logged against an envelope. A transfer is not spending, so a
     * leg may not be in one (EnvelopeService refuses the other way round); the person takes the row
     * out of the envelope first. Slice-12 security audit, medium 3.
     */
    TRANSFER_LEG_IN_ENVELOPE(
            "transfer-leg-in-envelope", 409, "One of these rows is logged against an envelope"),

    /**
     * One of two rows being paired is linked from a bill payment. A transfer is not a payment to a
     * third party, and a bill that recorded the row would later try to move or delete one leg.
     */
    TRANSFER_LEG_PAYS_BILL("transfer-leg-pays-bill", 409, "One of these rows pays a bill"),

    /**
     * A check-in can be started, answered and completed only for the current ISO week or the one
     * before, by the server's clock with a day's slack (weekly-check-in.md, decision 8).
     */
    CHECK_IN_WEEK_OUT_OF_RANGE(
            "check-in-week-out-of-range", 422, "That week cannot be checked in now"),

    /** Another week's draft is open. {@code params.week} names it, so the screen can offer it. */
    CHECK_IN_DRAFT_OPEN("check-in-draft-open", 409, "Another week's check-in is still open"),

    /** The check-in is completed, and a completed check-in is read-only. */
    CHECK_IN_COMPLETED("check-in-completed", 409, "This check-in is already finished"),

    /**
     * What the person answered, or saw, has changed since (decision 9). {@code params.items} lists
     * each affected item with its reason. Nothing was written.
     */
    CHECK_IN_STALE("check-in-stale", 409, "Something in this check-in changed"),

    /** A surplus is offered and step 4 has no answer. */
    CHECK_IN_INCOMPLETE("check-in-incomplete", 422, "Choose where the surplus goes"),

    PAYEE_RULE_LIMIT_REACHED(
            "payee-rule-limit-reached", 409, "This household has too many payee rules"),
    /** #97: the payee rules and the rules are one list, with one cap. */
    RULE_LIMIT_REACHED("rule-limit-reached", 409, "This household has too many rules"),
    CHARGE_RULE_LIMIT_REACHED(
            "charge-rule-limit-reached", 409, "This household has too many charge rules"),
    /** #163: a bill's statement names, capped per household. */
    STATEMENT_NAME_LIMIT_REACHED(
            "statement-name-limit-reached", 409, "This household has too many statement names"),

    /** The planner (ADR-0061, docs/features/planner.md). */
    SCENARIO_LIMIT_REACHED("scenario-limit-reached", 409, "This household has too many scenarios"),
    SCENARIO_CHANGE_LIMIT_REACHED(
            "scenario-change-limit-reached", 409, "This scenario has too many changes"),
    SCENARIO_NAME_TAKEN("scenario-name-taken", 409, "A scenario with this name already exists"),
    /** The scenario already changes that item; the response carries {@code changeId}. */
    SCENARIO_CHANGE_EXISTS(
            "scenario-change-exists", 409, "This scenario already changes that item"),
    /** The change's target is gone, or its payload no longer reads: it cannot be applied. */
    SCENARIO_CHANGE_NOT_APPLICABLE(
            "scenario-change-not-applicable", 422, "This change can no longer be applied"),

    /**
     * Correct balance when the account already holds the stated figure at the end of that day: a
     * correction of zero would be a ledger row that moves no money (#133).
     */
    BALANCE_ALREADY_MATCHES(
            "balance-already-matches", 422, "The balance already matches that figure"),

    /** The correction would be too large to store. Never a 500 (#133). */
    BALANCE_OUT_OF_RANGE(
            "balance-out-of-range", 422, "That balance is too far from the recorded one"),

    /**
     * A balance correction keeps its amount, date, payee, category and status; only its note can be
     * edited. Delete it and correct again (#133).
     */
    BALANCE_CORRECTION_FIXED(
            "balance-correction-fixed", 409, "A balance correction can only have its note changed"),

    /** Bank connections are off: the server has no connections key, or not the one needed. */
    CONNECTIONS_NOT_CONFIGURED(
            "connections-not-configured", 409, "Bank connections are not set up on this server"),
    /**
     * The administrator has not switched bank connections on (ADR-0077): nothing talks to the bank.
     * Listing, answering, unlinking and disconnecting still work.
     */
    BANK_CONNECTIONS_OFF(
            "bank-connections-off", 409, "Bank connections are turned off on this server"),
    /** The switch cannot go on without a usable connections key (ADR-0077). */
    BANK_CONNECTIONS_NO_KEY(
            "bank-connections-no-key", 422, "Bank connections need the server's key first"),
    ACKNOWLEDGEMENT_REQUIRED(
            "acknowledgement-required", 409, "Read and accept the bank connection notice first"),
    SYNC_IN_PROGRESS("sync-in-progress", 409, "This connection is already syncing"),
    ACCOUNT_ALREADY_LINKED("account-already-linked", 409, "This account is already linked"),
    CONNECTION_SUSPENDED("connection-suspended", 409, "This connection is suspended"),
    /** Moving synced rows into a new account would count them twice. */
    MOVE_NEEDS_EXISTING_ACCOUNT(
            "move-needs-existing-account", 400, "Rows can only be moved to an existing account"),
    /** An account opened with the bank's balance already holds its earlier rows. */
    MOVE_INTO_BANK_OPENED_ACCOUNT(
            "move-into-bank-opened-account",
            400,
            "Rows can't be moved into an account opened with the bank's balance"),
    /** Earlier rows are already in the opening balance the bank gave the account. */
    SYNC_FROM_BEFORE_OPENING(
            "sync-from-before-opening",
            400,
            "Sync can't start before the balance this account opened with"),
    PROVIDER_LIST_STALE(
            "provider-list-stale", 409, "The list of bank accounts is out of date; load it again"),
    LINK_CURRENCY_MISMATCH(
            "link-currency-mismatch", 422, "The two accounts are in different currencies"),
    SETUP_TOKEN_REJECTED("setup-token-rejected", 422, "The setup token was not accepted"),
    /** Unreachable: no answer in time, or no connection (DNS, TCP, TLS). */
    PROVIDER_UNAVAILABLE("provider-unavailable", 502, "The bank data provider is unavailable"),
    /** The provider refused the credential (401, 403), or it no longer passes the allowlist. */
    PROVIDER_REFUSED("provider-refused", 502, "The bank data provider refused this connection"),
    /** The provider answered 402: the person's subscription there needs attention. */
    PROVIDER_PAYMENT_REQUIRED(
            "provider-payment-required", 502, "The bank data provider asked for payment"),
    /** The provider answered with another error status. */
    PROVIDER_ERROR("provider-error", 502, "The bank data provider answered with an error"),
    /** An answer came, but compressed, too large, or not readable as the provider's format. */
    PROVIDER_UNREADABLE(
            "provider-unreadable", 502, "The bank data provider's answer could not be read"),
    /** The provider answered with a redirect, which is never followed (control C8). */
    PROVIDER_REDIRECTED(
            "provider-redirected", 502, "The bank data provider sent the request elsewhere"),
    /**
     * The bank row an action chose is no longer what was offered: it changed, something else took
     * it, the offer expired, or the action no longer matches it. Ask for candidates again. The same
     * code answers a "Same one?" question that changed since it was read; read it again.
     */
    BANK_MATCH_STALE("bank-match-stale", 409, "That bank match is no longer current"),

    /**
     * The matcher's question or waiting row is no longer what was shown: it was paired, answered,
     * changed or left the window since it was read (ADR-0082). Read the list again.
     */
    BANK_PAIR_STALE("bank-pair-stale", 409, "That match is no longer current"),

    /**
     * Undoing a matched pair would take back more than the match made: the transfer was changed,
     * split or paid more card items since (ADR-0082). Undo the card payment instead.
     */
    BANK_PAIR_CHANGED("bank-pair-changed", 409, "That match was changed since it was made"),

    /** An edit would rewrite the amount or date of a row the bank sent. */
    BANK_ROW_FIXED("bank-row-fixed", 409, "The bank's amount and date cannot be changed"),

    /**
     * The transaction is split across categories (#96): its lines say where the money went, so a
     * single category, a new amount without new lines, an envelope, a transfer or cash back would
     * contradict them. {@code params.reason} names the owner when one blocks the split.
     */
    TRANSACTION_SPLIT("transaction-split", 409, "This transaction is split across categories"),

    /** The split lines do not add up to the amount; {@code params.remainder} is what is left. */
    SPLIT_SUM_MISMATCH("split-sum-mismatch", 422, "The split does not add up to the amount"),

    /**
     * A bill saving up (ADR-0093) cannot take a schedule paid more often than every 2 months; the
     * same request switches it off with {@code saveUp: null} (M6).
     */
    SAVE_UP_SCHEDULE("save-up-schedule", 409, "This bill is saving up; switch it off first"),
    /** A bill saving up never pays a debt, from either side (D4). */
    SAVE_UP_PAYS_A_DEBT("save-up-pays-a-debt", 409, "A bill that saves up cannot pay off a debt"),
    /** 50 open funds per household, 12 funds per bill (L1). */
    SAVE_UP_LIMIT("save-up-limit", 409, "No more bills can save up"),
    /** Deleting the account a bill saving up keeps its money in (ADR-0093, H2). */
    ACCOUNT_SAVES_FOR_A_BILL("account-saves-for-a-bill", 409, "A bill saves up in this account"),
    /** Set aside for a bill that is not saving up. */
    BILL_NOT_SAVING_UP("bill-not-saving-up", 409, "This bill is not saving up"),
    /** A move back from savings for a payment paid from savings itself. */
    BILL_PAID_FROM_SAVINGS(
            "bill-paid-from-savings", 409, "This bill was paid from its savings account"),
    /**
     * While a move back from savings exists, the payment's amount is frozen (D13): undo the move
     * first.
     */
    BILL_FUND_MOVED("bill-fund-moved", 409, "Undo the move from savings first"),

    TAG_NAME_TAKEN("tag-name-taken", 409, "Another tag already has that name"),
    TAG_LIMIT_REACHED("tag-limit-reached", 409, "This household has as many tags as it can have"),
    TAG_MERGE_SELF("tag-merge-self", 422, "A tag cannot be merged into itself"),

    RATE_LIMITED("rate-limited", 429, "Too many attempts"),
    /**
     * Nightjar's own limit on requests to the bank data provider (bank connections rule 15), which
     * keeps the person's provider access from being disabled for over-asking. Never the provider's
     * limit: that is {@link #PROVIDER_RATE_LIMITED}.
     */
    BANK_CALLS_LIMITED(
            "bank-calls-limited", 429, "Nightjar's limit on requests to the bank provider"),
    /** The bank data provider itself answered 429. */
    PROVIDER_RATE_LIMITED(
            "provider-rate-limited", 429, "The bank data provider asked for fewer requests"),
    INTERNAL_ERROR("internal-error", 500, "Internal error");

    private final String code;
    private final int status;
    private final String title;

    ErrorCode(String code, int status, String title) {
        this.code = code;
        this.status = status;
        this.title = title;
    }

    public String code() {
        return code;
    }

    public int status() {
        return status;
    }

    public String title() {
        return title;
    }
}
