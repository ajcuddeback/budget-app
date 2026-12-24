package com.budgetowl.instance.domain;

/**
 * Which of FHFA's quarterly, not seasonally adjusted, indexes a home follows (ADR-0072).
 *
 * <p>Purchase-only is preferred: it is built from sales alone. It covers every state and the 100
 * largest metro areas, from 1991. All-transactions adds refinance appraisals and covers every metro
 * area, from as early as 1975; it is used where purchase-only does not reach.
 */
public enum HousePriceSeries {
    PURCHASE_ONLY,
    ALL_TRANSACTIONS
}
