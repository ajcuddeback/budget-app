-- #129: income source names are unique only among recurring sources.
--
-- A household with sporadic bonuses through the year needs several one-time sources called
-- "Bonus". Recurring sources keep unique names, so a paycheck and a deposit's payee-name match
-- stay unambiguous. The index keeps its name: IncomeService maps a violation of it to
-- 409 income-name-taken.
--
-- Additive: the new index is strictly weaker than the old one, so every existing row satisfies
-- it and no data changes. A one-time and a recurring source may share a name (the one-time one
-- is not in the index).
DROP INDEX ux_income_sources_household_name;

CREATE UNIQUE INDEX ux_income_sources_household_name
    ON income_sources (household_id, lower(name))
    WHERE schedule <> 'ONE_TIME';
