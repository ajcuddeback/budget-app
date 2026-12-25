-- The demo household (tools/ui/fixtures/demo-data.ts) as a 0.6.11 install holds it at V67, written
-- the way that release writes it: every money action owns the ledger row it recorded (ADR-0045).
-- Loaded by persistence/UpgradeFrom0611IT, which migrates it to the latest version and checks that
-- every row still means what it meant. Fixed dates in the demo's month (August 2026), never today.
--
-- Written against the V67 schema. Do not add a column a later migration introduced: the point is
-- the shape the previous release left behind.

-- ------------------------------------------------------------------------------ the household
INSERT INTO users (id, email, display_name) VALUES
    ('11111111-1111-4111-8111-111111111111', 'alex@example.test', 'Alex Rivera'),
    ('33333333-3333-4333-8333-333333333333', 'sam@example.test', 'Sam Rivera'),
    ('44444444-4444-4444-8444-444444444444', 'jo@example.test', 'Jo Rivera');
INSERT INTO households (id, name, base_currency) VALUES
    ('22222222-2222-4222-8222-222222222222', 'Rivera Household', 'USD');
INSERT INTO household_members (id, household_id, user_id, role) VALUES
    ('55555555-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     '11111111-1111-4111-8111-111111111111', 'OWNER'),
    ('55555555-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     '33333333-3333-4333-8333-333333333333', 'MEMBER'),
    ('55555555-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222',
     '44444444-4444-4444-8444-444444444444', 'VIEWER');

-- ------------------------------------------------------------------------------- accounts
INSERT INTO accounts (id, household_id, name, type, currency, opening_balance, archived) VALUES
    ('a0000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'Everyday Checking', 'CHECKING', 'USD', 1641.7500, false),
    ('a0000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'Emergency Fund', 'SAVINGS', 'USD', 5620.0000, false),
    ('a0000000-0000-4000-8000-000000000004', '22222222-2222-4222-8222-222222222222',
     'Berlin Savings', 'SAVINGS', 'EUR', 1200.0000, false),
    ('a0000000-0000-4000-8000-000000000005', '22222222-2222-4222-8222-222222222222',
     'Old Joint Account', 'CHECKING', 'USD', 84.6000, true);
INSERT INTO accounts (id, household_id, name, last_four, type, currency, opening_balance,
                      credit_limit, statement_day, due_day, apr) VALUES
    ('a0000000-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222',
     'Travel Card', '4417', 'CREDIT_CARD', 'USD', -215.2400, 5000.0000, 3, 28, 22.9900);

INSERT INTO categories (id, household_id, name, kind) VALUES
    ('c0000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Income', 'INCOME'),
    ('c0000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222', 'Groceries', 'EXPENSE'),
    ('c0000000-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222', 'Rent', 'EXPENSE'),
    ('c0000000-0000-4000-8000-000000000004', '22222222-2222-4222-8222-222222222222', 'Eating Out', 'EXPENSE'),
    ('c0000000-0000-4000-8000-000000000005', '22222222-2222-4222-8222-222222222222', 'Phone', 'EXPENSE');
INSERT INTO payees (id, household_id, name) VALUES
    ('b0000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Corner Market'),
    ('b0000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222', 'Trattoria Roma');

-- ------------------------------------------------------------------- plain ledger rows
INSERT INTO transactions (id, household_id, account_id, date, amount, payee_id, category_id, status, note) VALUES
    -- groceries, the row the envelope's synced entry follows
    ('70000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-04', -84.2000,
     'b0000000-0000-4000-8000-000000000001', 'c0000000-0000-4000-8000-000000000002', 'CLEARED', NULL),
    -- a card purchase, later paid by the card payment below (a card item)
    ('70000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000003', '2026-08-05', -62.0000,
     'b0000000-0000-4000-8000-000000000002', 'c0000000-0000-4000-8000-000000000004', 'CLEARED', NULL),
    -- a refund on the card
    ('70000000-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000003', '2026-08-06', 12.0000,
     'b0000000-0000-4000-8000-000000000002', 'c0000000-0000-4000-8000-000000000004', 'PENDING', 'Refund'),
    -- an uncategorised row the check-in categorised
    ('70000000-0000-4000-8000-000000000004', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000003', '2026-08-07', -18.5000,
     NULL, NULL, 'CLEARED', NULL),
    -- a euro row, so a second currency is in the balances
    ('70000000-0000-4000-8000-000000000005', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000004', '2026-08-02', -3.3300,
     NULL, NULL, 'RECONCILED', 'Bank fee');
-- card interest
INSERT INTO transactions (id, household_id, account_id, date, amount, status, card_charge) VALUES
    ('70000000-0000-4000-8000-000000000006', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000003', '2026-08-03', -4.1200, 'CLEARED', 'INTEREST');
-- a balance correction (V65): plain, no payee, category or transfer
INSERT INTO transactions (id, household_id, account_id, date, amount, status, balance_correction) VALUES
    ('70000000-0000-4000-8000-000000000007', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000002', '2026-08-08', 0.4200, 'CLEARED', true);

-- ----------------------------------------------------------- a transfer, checking → savings
INSERT INTO transactions (id, household_id, account_id, date, amount, status, transfer_group_id) VALUES
    ('70000000-0000-4000-8000-000000000011', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-09', -500.0000, 'CLEARED',
     '7f000000-0000-4000-8000-000000000001'),
    ('70000000-0000-4000-8000-000000000012', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000002', '2026-08-09', 500.0000, 'CLEARED',
     '7f000000-0000-4000-8000-000000000001');

-- ---------------------------------------------------------- a paycheck received (V54, ADR-0045)
INSERT INTO income_sources (id, household_id, name, amount, schedule, day_of_month, account_id,
                            source_of_truth, start_date) VALUES
    ('15000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Salary',
     2400.0000, 'MONTHLY', 1, 'a0000000-0000-4000-8000-000000000001', 'MANUAL_ESTIMATE', '2026-01-01');
INSERT INTO income_terms (id, household_id, income_source_id, effective_from, pay_kind, amount) VALUES
    ('15100000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     '15000000-0000-4000-8000-000000000001', NULL, 'FIXED', 2400.0000);
INSERT INTO transactions (id, household_id, account_id, date, amount, category_id, status) VALUES
    ('70000000-0000-4000-8000-000000000021', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-01', 2400.0000,
     'c0000000-0000-4000-8000-000000000001', 'CLEARED');
INSERT INTO income_receipts (id, household_id, income_source_id, pay_date, received_amount,
                             transaction_id, recorded_transaction) VALUES
    ('15200000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     '15000000-0000-4000-8000-000000000001', '2026-08-01', 2400.0000,
     '70000000-0000-4000-8000-000000000021', true);

-- ------------------------------------------------------ bills: Rent paid with Paid from (V56)
INSERT INTO bills (id, household_id, name, category_id, expected_amount, schedule, day_of_month,
                   amount_varies, start_date, paid_from_account_id) VALUES
    ('b1000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Rent',
     'c0000000-0000-4000-8000-000000000003', 1450.0000, 'MONTHLY', 1, false, '2026-01-01',
     'a0000000-0000-4000-8000-000000000001'),
    ('b1000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222', 'Phone',
     'c0000000-0000-4000-8000-000000000005', 45.0000, 'MONTHLY', 12, false, '2026-01-01',
     'a0000000-0000-4000-8000-000000000001'),
    ('b1000000-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222', 'Car payment',
     NULL, 350.0000, 'MONTHLY', 15, false, '2026-01-01',
     'a0000000-0000-4000-8000-000000000001');
INSERT INTO bill_terms (id, household_id, bill_id, effective_from, expected_amount, amount_varies) VALUES
    ('b1100000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'b1000000-0000-4000-8000-000000000001', NULL, 1450.0000, false),
    ('b1100000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'b1000000-0000-4000-8000-000000000002', NULL, 45.0000, false),
    ('b1100000-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222',
     'b1000000-0000-4000-8000-000000000003', NULL, 350.0000, false);
INSERT INTO transactions (id, household_id, account_id, date, amount, category_id, status) VALUES
    ('70000000-0000-4000-8000-000000000031', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-01', -1450.0000,
     'c0000000-0000-4000-8000-000000000003', 'CLEARED'),
    -- the Phone bill, marked paid in the check-in with Paid from (V63)
    ('70000000-0000-4000-8000-000000000032', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-12', -45.0000,
     'c0000000-0000-4000-8000-000000000005', 'CLEARED'),
    -- the Car payment bill, which is also the debt payment below
    ('70000000-0000-4000-8000-000000000033', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-15', -350.0000, NULL, 'CLEARED');
INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date, expected_amount, status,
                              actual_amount, paid_date, transaction_id, status_source,
                              recorded_transaction) VALUES
    ('b1200000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'b1000000-0000-4000-8000-000000000001', '2026-08-01', '2026-08-01', 1450.0000, 'PAID',
     1450.0000, '2026-08-01', '70000000-0000-4000-8000-000000000031', 'MANUAL', true),
    ('b1200000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'b1000000-0000-4000-8000-000000000002', '2026-08-01', '2026-08-12', 45.0000, 'PAID',
     45.0000, '2026-08-12', '70000000-0000-4000-8000-000000000032', 'MANUAL', true),
    ('b1200000-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222',
     'b1000000-0000-4000-8000-000000000003', '2026-08-01', '2026-08-15', 350.0000, 'PAID',
     350.0000, '2026-08-15', '70000000-0000-4000-8000-000000000033', 'MANUAL', true),
    -- last month's Phone bill, skipped
    ('b1200000-0000-4000-8000-000000000004', '22222222-2222-4222-8222-222222222222',
     'b1000000-0000-4000-8000-000000000002', '2026-07-01', '2026-07-12', 45.0000, 'SKIPPED',
     NULL, NULL, NULL, 'MANUAL', false);

-- ------------------------------------------------------------------- envelopes (V46)
INSERT INTO envelopes (id, household_id, name, category_id, period, amount) VALUES
    ('e0000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Groceries',
     'c0000000-0000-4000-8000-000000000002', '2026-08-01', 400.0000);
INSERT INTO envelope_entries (id, household_id, envelope_id, date, amount, payee_id, note, source,
                              transaction_id, recorded_transaction) VALUES
    ('e1000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'e0000000-0000-4000-8000-000000000001', '2026-08-04', 84.2000,
     'b0000000-0000-4000-8000-000000000001', NULL, 'SYNCED',
     '70000000-0000-4000-8000-000000000001', false),
    ('e1000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'e0000000-0000-4000-8000-000000000001', '2026-08-10', 9.5000, NULL, 'Farmers market cash',
     'MANUAL', NULL, false);

-- ------------------------------------- a goal with a contribution that moved money (ADR-0045)
INSERT INTO goals (id, household_id, name, currency, target_amount, target_month, starting_amount,
                   account_id) VALUES
    ('90000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Summer trip',
     'USD', 2400.0000, '2027-06-01', 300.0000, 'a0000000-0000-4000-8000-000000000002');
INSERT INTO goal_contribution_steps (id, household_id, goal_id, from_period, monthly_amount) VALUES
    ('91000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     '90000000-0000-4000-8000-000000000001', '2026-08-01', 150.0000);
INSERT INTO transactions (id, household_id, account_id, date, amount, status, transfer_group_id) VALUES
    ('70000000-0000-4000-8000-000000000041', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-10', -150.0000, 'CLEARED',
     '7f000000-0000-4000-8000-000000000041'),
    ('70000000-0000-4000-8000-000000000042', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000002', '2026-08-10', 150.0000, 'CLEARED',
     '7f000000-0000-4000-8000-000000000041');
INSERT INTO goal_contributions (id, household_id, goal_id, contributed_on, period, amount,
                                transaction_id, provenance, recorded_transaction) VALUES
    ('92000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     '90000000-0000-4000-8000-000000000001', '2026-08-10', '2026-08-01', 150.0000,
     '70000000-0000-4000-8000-000000000042', 'CHECK_IN', true);

-- --------------------------------------------- debts: a car loan paid by its bill, and the card
INSERT INTO debts (id, household_id, name, kind, type, servicer, currency, apr, minimum_payment,
                   original_balance, anchor_balance, anchor_date, balance_source, bill_id,
                   original_term_months) VALUES
    ('d0000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Car loan',
     'INSTALLMENT', 'CAR_LOAN', 'Northside Credit Union', 'USD', 6.4900, 350.0000, 18000.0000,
     9400.0000, '2026-07-15', 'CONFIRMED', 'b1000000-0000-4000-8000-000000000003', 60);
INSERT INTO debts (id, household_id, name, kind, type, currency, apr, minimum_payment,
                   anchor_balance, anchor_date, balance_source, account_id, balance_from_account) VALUES
    ('d0000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222', 'Travel Card',
     'CREDIT_CARD', 'CREDIT_CARD', 'USD', 22.9900, 35.0000, 215.2400, '2026-08-03',
     'LINKED_STATEMENT', 'a0000000-0000-4000-8000-000000000003', true);
INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount, interest, principal,
                           balance_after, provenance, transaction_id, bill_occurrence_id,
                           paid_from_account_id, recorded_transaction) VALUES
    ('d1000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'd0000000-0000-4000-8000-000000000001', '2026-08-15', 350.0000, 50.8400, 299.1600,
     9100.8400, 'USER_LOGGED', '70000000-0000-4000-8000-000000000033',
     'b1200000-0000-4000-8000-000000000003', 'a0000000-0000-4000-8000-000000000001', false);

-- -------------------------- a card payment from checking that paid the card item above (V51/V52)
INSERT INTO card_payment_groups (id, household_id, from_account_id, date, total, currency) VALUES
    ('cb000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-11', 100.0000, 'USD');
INSERT INTO transactions (id, household_id, account_id, date, amount, status, transfer_group_id,
                          card_payment_group_id) VALUES
    ('70000000-0000-4000-8000-000000000051', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000001', '2026-08-11', -100.0000, 'CLEARED',
     '7f000000-0000-4000-8000-000000000051', 'cb000000-0000-4000-8000-000000000001'),
    ('70000000-0000-4000-8000-000000000052', '22222222-2222-4222-8222-222222222222',
     'a0000000-0000-4000-8000-000000000003', '2026-08-11', 100.0000, 'CLEARED',
     '7f000000-0000-4000-8000-000000000051', 'cb000000-0000-4000-8000-000000000001');
INSERT INTO card_item_payments (id, household_id, item_id, payment_id, amount) VALUES
    ('cc000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     '70000000-0000-4000-8000-000000000002', '70000000-0000-4000-8000-000000000052', 62.0000);
INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount, interest, principal,
                           balance_after, provenance, transaction_id, paid_from_account_id,
                           card_payment_transfer_group_id, recorded_transaction) VALUES
    ('d1000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'd0000000-0000-4000-8000-000000000002', '2026-08-11', 100.0000, 0.0000, 100.0000,
     115.2400, 'AUTO_MATCHED', '70000000-0000-4000-8000-000000000052',
     'a0000000-0000-4000-8000-000000000001', '7f000000-0000-4000-8000-000000000051', false);

-- --------------------------------------------------------------------- a completed check-in
INSERT INTO check_ins (id, household_id, week_start, status, window_start, started_by, completed_by,
                       completed_at, currency, week_target, week_spending, next_week_target) VALUES
    ('ce000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', '2026-08-10',
     'COMPLETED', '2026-08-03', '11111111-1111-4111-8111-111111111111',
     '11111111-1111-4111-8111-111111111111', '2026-08-16T18:00:00Z', 'USD', 350.0000, 170.2000,
     350.0000);
INSERT INTO check_in_answers (id, household_id, check_in_id, item_kind, choice, transaction_id,
                              category_id, answered_by) VALUES
    ('ca000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'ce000000-0000-4000-8000-000000000001', 'CATEGORIZE', 'CATEGORY',
     '70000000-0000-4000-8000-000000000004', 'c0000000-0000-4000-8000-000000000004',
     '11111111-1111-4111-8111-111111111111');
INSERT INTO check_in_answers (id, household_id, check_in_id, item_kind, choice, bill_id, due_date,
                              paid_from_account_id, answered_by) VALUES
    ('ca000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'ce000000-0000-4000-8000-000000000001', 'OVERDUE_BILL', 'MARK_PAID',
     'b1000000-0000-4000-8000-000000000002', '2026-08-12',
     'a0000000-0000-4000-8000-000000000001', '11111111-1111-4111-8111-111111111111');
INSERT INTO check_in_answers (id, household_id, check_in_id, item_kind, choice, goal_id, amount,
                              account_id, answered_by) VALUES
    ('ca000000-0000-4000-8000-000000000003', '22222222-2222-4222-8222-222222222222',
     'ce000000-0000-4000-8000-000000000001', 'ALLOCATION', 'GOAL',
     '90000000-0000-4000-8000-000000000001', 150.0000, 'a0000000-0000-4000-8000-000000000001',
     '11111111-1111-4111-8111-111111111111');

-- ------------------------------------- the check-in's "always file here" answers (payee rules)
-- Inserted in the opposite order to the payees' names, so V81's order (by name) is visible.
INSERT INTO payee_rules (id, household_id, payee_id, category_id, created_by) VALUES
    ('e7000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'b0000000-0000-4000-8000-000000000002', 'c0000000-0000-4000-8000-000000000004',
     '11111111-1111-4111-8111-111111111111'),
    ('e7000000-0000-4000-8000-000000000002', '22222222-2222-4222-8222-222222222222',
     'b0000000-0000-4000-8000-000000000001', 'c0000000-0000-4000-8000-000000000002',
     '11111111-1111-4111-8111-111111111111');

-- -------------------------------------------------------------------- an asset with a value
INSERT INTO assets (id, household_id, name, kind, currency, valuation, debt_id) VALUES
    ('a5000000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222', 'Hatchback',
     'VEHICLE', 'USD', 'MANUAL', 'd0000000-0000-4000-8000-000000000001');
INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of) VALUES
    ('a5100000-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
     'a5000000-0000-4000-8000-000000000001', 14200.0000, '2026-08-01');
