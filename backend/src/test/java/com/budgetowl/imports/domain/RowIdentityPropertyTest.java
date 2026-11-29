package com.budgetowl.imports.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Re-importing a file adds nothing, and two genuinely identical rows in one file both survive
 * (docs/features/file-import.md rule 9 and its testing notes).
 *
 * <p>Modelled on the multiset the unique index sees: a row is written exactly when its {@code
 * external_id} is not already in the ledger. The written-out files and the seeded sample
 * deliberately hold many identical rows — a small set of dates, amounts and payees — because the
 * ordinal is what is under test.
 */
class RowIdentityPropertyTest {

    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-00000000a001");

    private static final long SEED = 20261129L;
    private static final int SAMPLES = 500;

    private static final String[] AMOUNTS = {"-3.5000", "-3.50", "12.00", "-12.0000"};
    private static final String[] PAYEES = {"BLUE BOTTLE", "blue bottle", "CORNER SHOP", ""};

    static Stream<Arguments> statementsWithTheirIdenticalRows() {
        ReadRow coffee = row(3, "-3.50", "BLUE BOTTLE");
        return Stream.of(
                Arguments.of("an empty file", List.of()),
                Arguments.of("one row", List.of(coffee)),
                Arguments.of("forty identical coffees", Collections.nCopies(40, coffee)),
                Arguments.of(
                        "the same coffee at two scales",
                        List.of(coffee, row(3, "-3.5000", "BLUE BOTTLE"))),
                Arguments.of(
                        "payees differing only in case",
                        List.of(coffee, row(3, "-3.50", "blue bottle"), coffee)),
                Arguments.of(
                        "a row with no payee among identical ones",
                        List.of(row(1, "12.00", ""), coffee, row(1, "12.00", ""), coffee)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("statementsWithTheirIdenticalRows")
    void importingAnyPermutationOfAnImportedFileAddsNothing(String file, List<ReadRow> rows) {
        List<ReadRow> reversed = new ArrayList<>(rows);
        Collections.reverse(reversed);

        assertReimportAddsNothing(rows, reversed, file);
    }

    @Test
    void importingAnySampledPermutationOfAnySampledFileAddsNothing() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            List<ReadRow> rows = statement(random);
            List<ReadRow> shuffled = new ArrayList<>(rows);
            Collections.shuffle(shuffled, random);

            assertReimportAddsNothing(rows, shuffled, "seed " + SEED + ", sample " + sample);
        }
    }

    @ParameterizedTest(name = "{0}, cut at {2}")
    @MethodSource("prefixes")
    void importingAPrefixThenTheWholeFileAddsExactlyTheSuffix(
            String file, List<ReadRow> rows, int cut) {
        assertPrefixThenWholeAddsSuffix(rows, cut, file);
    }

    static Stream<Arguments> prefixes() {
        return statementsWithTheirIdenticalRows()
                .flatMap(
                        file -> {
                            Object name = file.get()[0];
                            @SuppressWarnings("unchecked")
                            List<ReadRow> rows = (List<ReadRow>) file.get()[1];
                            return Stream.of(0, 1, rows.size() / 2, rows.size(), 40)
                                    .distinct()
                                    .map(cut -> Arguments.of(name, rows, cut));
                        });
    }

    @Test
    void importingASampledPrefixThenTheWholeSampledFileAddsExactlyTheSuffix() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            List<ReadRow> rows = statement(random);
            int cut = random.nextInt(0, 41);

            assertPrefixThenWholeAddsSuffix(rows, cut, "seed " + SEED + ", sample " + sample);
        }
    }

    private static void assertReimportAddsNothing(
            List<ReadRow> rows, List<ReadRow> permuted, String context) {
        Map<String, Integer> ledger = new HashMap<>();

        int first = importInto(ledger, rows, ImportFormat.QIF);
        int second = importInto(ledger, permuted, ImportFormat.QIF);

        assertThat(first)
                .as("%s: every row of a first import is written, of %s", context, rows)
                .isEqualTo(rows.size());
        assertThat(second)
                .as("%s: a re-import, in any order, writes nothing, of %s", context, permuted)
                .isZero();
    }

    private static void assertPrefixThenWholeAddsSuffix(
            List<ReadRow> rows, int cut, String context) {
        int split = Math.min(cut, rows.size());
        Map<String, Integer> ledger = new HashMap<>();

        importInto(ledger, rows.subList(0, split), ImportFormat.QIF);
        int added = importInto(ledger, rows, ImportFormat.QIF);

        assertThat(added)
                .as("%s: cut at %d of %s", context, cut, rows)
                .isEqualTo(rows.size() - split);
    }

    /**
     * Up to forty rows from a deliberately small set of dates, amounts and payees, so that many
     * rows are identical — the ordinal is what is under test.
     */
    private static List<ReadRow> statement(Random random) {
        int size = random.nextInt(0, 41);
        List<ReadRow> rows = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            rows.add(
                    row(
                            random.nextInt(1, 5),
                            AMOUNTS[random.nextInt(AMOUNTS.length)],
                            PAYEES[random.nextInt(PAYEES.length)]));
        }
        return rows;
    }

    private static ReadRow row(int day, String amount, String payee) {
        return new ReadRow(
                0,
                ReadRow.Kind.READY,
                LocalDate.of(2026, 8, day),
                new BigDecimal(amount),
                payee.isEmpty() ? null : payee,
                false,
                null,
                false,
                payee.toLowerCase(Locale.ROOT),
                null,
                null,
                null,
                null);
    }

    @Test
    void twoIdenticalCoffeesBothImportAndAThirdArrivesOnlyWhenItIsNew() {
        ReadRow coffee = coffee();
        Map<String, Integer> ledger = new HashMap<>();

        assertThat(importInto(ledger, List.of(coffee, coffee), ImportFormat.QIF)).isEqualTo(2);
        assertThat(importInto(ledger, List.of(coffee, coffee), ImportFormat.QIF)).isZero();
        assertThat(importInto(ledger, List.of(coffee, coffee, coffee), ImportFormat.QIF))
                .isEqualTo(1);
    }

    @Test
    void theAccountIsInsideTheHashSoTwoAccountsShareNoIdentity() {
        ReadRow withFitId = withIdentifier(coffee(), "20260801001");

        String one =
                RowIdentity.of(List.of(withFitId), ACCOUNT, ImportFormat.OFX).externalIds().get(0);
        String other =
                RowIdentity.of(List.of(withFitId), UUID.randomUUID(), ImportFormat.OFX)
                        .externalIds()
                        .get(0);

        assertThat(one).startsWith("ofx1:").hasSize(69).doesNotContain("20260801001");
        assertThat(other).isNotEqualTo(one);
    }

    @Test
    void aFitIdTheBankRepeatsFallsBackToFingerprints() {
        ReadRow a = withIdentifier(coffee(), "SAME");
        ReadRow b =
                withIdentifier(
                        new ReadRow(
                                0,
                                ReadRow.Kind.READY,
                                LocalDate.of(2026, 8, 2),
                                new BigDecimal("-9.00"),
                                "OTHER",
                                false,
                                null,
                                false,
                                "other",
                                null,
                                null,
                                null,
                                null),
                        "SAME");

        RowIdentity.Identities ids = RowIdentity.of(List.of(a, b), ACCOUNT, ImportFormat.OFX);

        assertThat(ids.reusedIdentifier()).isTrue();
        assertThat(ids.externalIds()).allMatch(id -> id.startsWith("fp1:"));
    }

    @Test
    void scaleDoesNotMakeTwoAmountsTwoIdentities() {
        ReadRow short1 = coffee();
        ReadRow long1 =
                new ReadRow(
                        0,
                        ReadRow.Kind.READY,
                        short1.date(),
                        new BigDecimal("-3.5000"),
                        short1.payee(),
                        false,
                        null,
                        false,
                        short1.payeeKey(),
                        null,
                        null,
                        null,
                        null);

        assertThat(RowIdentity.of(List.of(short1), ACCOUNT, ImportFormat.QIF).externalIds())
                .isEqualTo(RowIdentity.of(List.of(long1), ACCOUNT, ImportFormat.QIF).externalIds());
    }

    /** What the unique index does: write a row whose identity is not there yet. */
    private static int importInto(
            Map<String, Integer> ledger, List<ReadRow> rows, ImportFormat format) {
        int written = 0;
        for (String id : RowIdentity.of(rows, ACCOUNT, format).externalIds()) {
            if (ledger.putIfAbsent(id, 1) == null) {
                written++;
            }
        }
        return written;
    }

    private static ReadRow coffee() {
        return new ReadRow(
                0,
                ReadRow.Kind.READY,
                LocalDate.of(2026, 8, 3),
                new BigDecimal("-3.50"),
                "BLUE BOTTLE",
                false,
                null,
                false,
                "blue bottle",
                null,
                null,
                null,
                null);
    }

    private static ReadRow withIdentifier(ReadRow row, String identifier) {
        return new ReadRow(
                row.record(),
                row.kind(),
                row.date(),
                row.amount(),
                row.payee(),
                false,
                null,
                false,
                row.payeeKey(),
                identifier,
                null,
                null,
                null);
    }
}
