package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.IndexQuarter;
import com.budgetowl.instance.service.HousePriceIndexFile.Contents;
import com.budgetowl.instance.service.HousePriceIndexFile.Place;
import com.budgetowl.instance.service.HousePriceIndexFile.Refused;
import com.budgetowl.instance.service.HousePriceIndexFile.Series;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Reading FHFA's master file (ADR-0072), against the small sample checked in beside the tests. The
 * sample has the real file's columns and row shapes: series that are kept and series that are not.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HousePriceIndexFileTest {

    private static final String HEADER =
            "hpi_type,hpi_flavor,frequency,level,place_name,place_id,yr,period,index_nsa,index_sa\n";

    private static final Place OHIO = new Place(HousePriceArea.STATE, "OH");
    private static final Place COLUMBUS = new Place(HousePriceArea.METRO, "18140");
    private static final Place MANSFIELD = new Place(HousePriceArea.METRO, "31900");

    static byte[] sample() throws IOException {
        try (InputStream in =
                HousePriceIndexFileTest.class.getResourceAsStream(
                        "/house-price-index/hpi_master_sample.csv")) {
            return in.readAllBytes();
        }
    }

    @Test
    void the_sample_keeps_quarterly_traditional_state_and_metro_series_only() throws Exception {
        Contents contents = HousePriceIndexFile.read(sample());

        assertThat(contents.series().keySet())
                .containsExactlyInAnyOrder(
                        new Series(OHIO, HousePriceSeries.PURCHASE_ONLY),
                        new Series(OHIO, HousePriceSeries.ALL_TRANSACTIONS),
                        new Series(COLUMBUS, HousePriceSeries.PURCHASE_ONLY),
                        new Series(COLUMBUS, HousePriceSeries.ALL_TRANSACTIONS),
                        new Series(MANSFIELD, HousePriceSeries.ALL_TRANSACTIONS));
        assertThat(contents.names())
                .containsEntry(OHIO, "Ohio")
                .containsEntry(COLUMBUS, "Columbus, OH")
                .containsEntry(MANSFIELD, "Mansfield, OH")
                .hasSize(3);
        assertThat(contents.count(HousePriceArea.STATE)).isEqualTo(2);
        assertThat(contents.count(HousePriceArea.METRO)).isEqualTo(3);
    }

    @Test
    void the_index_is_the_not_seasonally_adjusted_one_read_from_its_text() throws Exception {
        TreeMap<IndexQuarter, BigDecimal> ohio =
                HousePriceIndexFile.read(sample())
                        .series()
                        .get(new Series(OHIO, HousePriceSeries.PURCHASE_ONLY));

        assertThat(ohio).hasSize(11);
        assertThat(ohio.firstKey()).isEqualTo(new IndexQuarter(2015, 1));
        assertThat(ohio.get(new IndexQuarter(2015, 1))).isEqualTo(new BigDecimal("220.4500"));
        assertThat(ohio.lastEntry().getKey()).isEqualTo(new IndexQuarter(2026, 3));
        assertThat(ohio.lastEntry().getValue()).isEqualTo(new BigDecimal("431.1700"));
    }

    @Test
    void a_blank_index_is_a_quarter_with_no_figure_not_a_refusal() throws Exception {
        TreeMap<IndexQuarter, BigDecimal> mansfield =
                HousePriceIndexFile.read(sample())
                        .series()
                        .get(new Series(MANSFIELD, HousePriceSeries.ALL_TRANSACTIONS));

        assertThat(mansfield.firstKey()).isEqualTo(new IndexQuarter(1985, 2));
    }

    @Test
    void the_file_read_in_pieces_of_any_size_reads_the_same() throws Exception {
        byte[] whole = sample();
        Contents expected = HousePriceIndexFile.read(whole);
        for (int piece : new int[] {1, 3, 7, 64, 1000}) {
            HousePriceIndexFile reader = new HousePriceIndexFile();
            for (int at = 0; at < whole.length; at += piece) {
                reader.accept(ByteBuffer.wrap(whole, at, Math.min(piece, whole.length - at)));
            }
            assertThat(reader.finish()).isEqualTo(expected);
        }
    }

    @Test
    void unix_line_endings_a_byte_order_mark_and_no_final_newline_are_read() throws Exception {
        String file =
                "\uFEFF"
                        + HEADER
                        + "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,431.17,430.00";

        Contents contents = HousePriceIndexFile.read(file.getBytes(StandardCharsets.UTF_8));

        assertThat(contents.series()).hasSize(1);
    }

    @Test
    void columns_are_found_by_name_whatever_their_order() throws Exception {
        String file =
                "index_nsa,place_id,place_name,level,frequency,hpi_flavor,hpi_type,period,yr\n"
                        + "431.17,OH,Ohio,State,quarterly,purchase-only,traditional,3,2026\n";

        Contents contents = HousePriceIndexFile.read(file.getBytes(StandardCharsets.UTF_8));

        assertThat(
                        contents.series()
                                .get(new Series(OHIO, HousePriceSeries.PURCHASE_ONLY))
                                .get(new IndexQuarter(2026, 3)))
                .isEqualByComparingTo("431.17");
    }

    @Test
    void a_quote_inside_a_quoted_name_is_read() throws Refused {
        assertThat(HousePriceIndexFile.fields("a,\"b, \"\"c\"\"\",d"))
                .containsExactly("a", "b, \"c\"", "d");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // a kept row's place id
                "traditional,purchase-only,quarterly,State,Ohio,Ohio,2026,3,431.17,",
                "traditional,purchase-only,quarterly,MSA,\"Columbus, OH\",1814,2026,3,431.17,",
                // its name
                "traditional,purchase-only,quarterly,State,,OH,2026,3,431.17,",
                // its year and quarter
                "traditional,purchase-only,quarterly,State,Ohio,OH,26,3,431.17,",
                "traditional,purchase-only,quarterly,State,Ohio,OH,2026,5,431.17,",
                "traditional,purchase-only,quarterly,State,Ohio,OH,1969,1,431.17,",
                // its index: an exponent, a sign, text, zero, too many digits
                "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,4e2,",
                "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,-431.17,",
                "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,n/a,",
                "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,0.00,",
                "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,1234567,",
                // the shape of the line
                "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,431.17",
                "traditional,purchase-only,quarterly,State,\"Ohio,OH,2026,3,431.17,",
            })
    void a_kept_row_that_is_not_the_shape_it_must_be_refuses_the_whole_file(String row) {
        byte[] file = (HEADER + row + "\n").getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> HousePriceIndexFile.read(file)).isInstanceOf(Refused.class);
    }

    @Test
    void a_row_that_is_not_kept_is_not_judged_beyond_its_field_count() throws Exception {
        String file =
                HEADER
                        + "traditional,purchase-only,monthly,USA or Census Division,x,DV_ENC,26,13,"
                        + "1e9,\n";

        assertThat(HousePriceIndexFile.read(file.getBytes(StandardCharsets.UTF_8)).series())
                .isEmpty();
    }

    @Test
    void a_missing_column_refuses_the_file() {
        String file =
                "hpi_type,hpi_flavor,frequency,level,place_name,place_id,yr,period,index_sa\n";

        assertThatThrownBy(() -> HousePriceIndexFile.read(file.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(
                        Refused.class,
                        refused -> assertThat(refused.reason()).isEqualTo("missing-column"));
    }

    @Test
    void the_same_quarter_twice_in_one_series_refuses_the_file() {
        String row = "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,431.17,\n";
        byte[] file = (HEADER + row + row).getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> HousePriceIndexFile.read(file))
                .isInstanceOfSatisfying(
                        Refused.class,
                        refused -> assertThat(refused.reason()).isEqualTo("duplicate-quarter"));
    }

    @Test
    void bytes_that_are_not_utf_8_refuse_the_file() {
        byte[] head = HEADER.getBytes(StandardCharsets.UTF_8);
        byte[] file = new byte[head.length + 3];
        System.arraycopy(head, 0, file, 0, head.length);
        file[head.length] = (byte) 0xC3;
        file[head.length + 1] = (byte) 0x28;
        file[head.length + 2] = '\n';

        assertThatThrownBy(() -> HousePriceIndexFile.read(file))
                .isInstanceOfSatisfying(
                        Refused.class,
                        refused -> assertThat(refused.reason()).isEqualTo("not-utf-8"));
    }

    @Test
    void a_line_past_the_limit_is_refused_without_reading_on() {
        HousePriceIndexFile reader = new HousePriceIndexFile();
        reader.accept(ByteBuffer.wrap(HEADER.getBytes(StandardCharsets.UTF_8)));
        reader.accept(ByteBuffer.wrap(new byte[HousePriceIndexFile.MAXIMUM_LINE_LENGTH + 1]));

        assertThat(reader.refusal()).isEqualTo("line-too-long");
        assertThatThrownBy(reader::finish).isInstanceOf(Refused.class);
    }

    @Test
    void an_empty_file_is_refused() {
        assertThatThrownBy(() -> HousePriceIndexFile.read(new byte[0]))
                .isInstanceOfSatisfying(
                        Refused.class, refused -> assertThat(refused.reason()).isEqualTo("empty"));
    }

    @Test
    void an_index_that_rounds_up_to_the_ceiling_is_refused_not_left_to_the_database() {
        String file =
                HEADER + "traditional,purchase-only,quarterly,State,Ohio,OH,2026,3,99999.99995,\n";

        assertThatThrownBy(() -> HousePriceIndexFile.read(file.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(
                        Refused.class,
                        refused -> assertThat(refused.reason()).isEqualTo("bad-index"));
    }

    @Test
    void more_states_than_there_are_refuses_the_file() {
        StringBuilder file = new StringBuilder(HEADER);
        for (int i = 0; i <= HousePriceIndexFile.MAXIMUM_STATES; i++) {
            String code = "" + (char) ('A' + i / 26) + (char) ('A' + i % 26);
            file.append("traditional,purchase-only,quarterly,State,S,")
                    .append(code)
                    .append(",2026,3,100,\n");
        }

        assertThatThrownBy(
                        () ->
                                HousePriceIndexFile.read(
                                        file.toString().getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(
                        Refused.class,
                        refused -> assertThat(refused.reason()).isEqualTo("too-many-places"));
    }

    @Test
    void more_metro_areas_than_the_cap_refuses_the_file() {
        StringBuilder file = new StringBuilder(HEADER);
        for (int i = 0; i <= HousePriceIndexFile.MAXIMUM_METROS; i++) {
            file.append("traditional,all-transactions,quarterly,MSA,M,")
                    .append(10000 + i)
                    .append(",2026,3,100,\n");
        }

        assertThatThrownBy(
                        () ->
                                HousePriceIndexFile.read(
                                        file.toString().getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(
                        Refused.class,
                        refused -> assertThat(refused.reason()).isEqualTo("too-many-places"));
    }

    @Test
    void a_series_longer_than_the_cap_refuses_the_file() {
        StringBuilder file = new StringBuilder(HEADER);
        int quarters = 0;
        for (int year = 1970; quarters <= HousePriceIndexFile.MAXIMUM_QUARTERS; year++) {
            for (int quarter = 1; quarter <= 4; quarter++, quarters++) {
                file.append("traditional,purchase-only,quarterly,State,Ohio,OH,")
                        .append(year)
                        .append(',')
                        .append(quarter)
                        .append(",100,\n");
            }
        }

        assertThatThrownBy(
                        () ->
                                HousePriceIndexFile.read(
                                        file.toString().getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(
                        Refused.class,
                        refused -> assertThat(refused.reason()).isEqualTo("series-too-long"));
    }
}
