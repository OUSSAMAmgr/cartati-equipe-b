package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class ClearingCsvTest {

    private static final UUID FILE = UUID.fromString("9b1f0c2e-4d3a-4f5e-8a7b-1c2d3e4f5a6b");
    private static final UUID TX = UUID.fromString("3f2a9c1e-7b4d-4e8a-9c21-5d6e7f809a1b");
    private static final UUID REFUND = UUID.fromString("0a0b0c0d-0000-4000-8000-000000000001");

    private static final ClearingCsv.Header HEADER = new ClearingCsv.Header(FILE, "BANK_C",
            LocalDate.parse("2026-12-12"), 2, Instant.parse("2026-12-11T23:00:00Z"),
            Instant.parse("2026-12-12T23:00:00Z"), Instant.parse("2026-12-12T23:01:00.120Z"));

    private static ClearingLine capture(int no, long amount) {
        return new ClearingLine(no, ClearingLineType.CAPTURE, TX, null, "BANK_A", "M-0000000001",
                "453210******0011", amount, "MAD", Instant.parse("2026-12-12T10:15:30.512Z"), "A1B2C3");
    }

    private static ClearingLine refund(int no, long amount) {
        return new ClearingLine(no, ClearingLineType.REFUND, TX, REFUND, "BANK_A", "M-0000000001",
                "453210******0011", amount, "MAD", Instant.parse("2026-12-12T11:00:00Z"), "A1B2C3");
    }

    @Test
    void the_file_has_a_header_one_line_per_operation_and_control_totals() {
        List<ClearingLine> lines = List.of(capture(1, 1250), refund(2, 2000));
        ClearingTotals totals = ClearingTotals.of(lines);

        String csv = ClearingCsv.format(HEADER, lines, totals);

        assertThat(csv).isEqualTo("""
                H;9b1f0c2e-4d3a-4f5e-8a7b-1c2d3e4f5a6b;BANK_C;2026-12-12;2;2026-12-11T23:00:00Z;2026-12-12T23:00:00Z;2026-12-12T23:01:00.120Z
                D;CAPTURE;3f2a9c1e-7b4d-4e8a-9c21-5d6e7f809a1b;;BANK_A;M-0000000001;453210******0011;1250;MAD;2026-12-12T10:15:30.512Z;A1B2C3
                D;REFUND;3f2a9c1e-7b4d-4e8a-9c21-5d6e7f809a1b;0a0b0c0d-0000-4000-8000-000000000001;BANK_A;M-0000000001;453210******0011;2000;MAD;2026-12-12T11:00:00Z;A1B2C3
                T;2;1;1250;1;2000;-750
                """);
    }

    @Test
    void an_empty_day_still_has_a_header_and_zero_totals() {
        String csv = ClearingCsv.format(HEADER, List.of(), ClearingTotals.of(List.of()));

        assertThat(csv.lines()).hasSize(2).last().isEqualTo("T;0;0;0;0;0;0");
    }

    @Test
    void the_checksum_is_the_sha256_of_the_utf8_content_and_changes_with_a_single_cent() {
        String one = ClearingCsv.format(HEADER, List.of(capture(1, 1250)), ClearingTotals.of(List.of(capture(1, 1250))));
        String other = ClearingCsv.format(HEADER, List.of(capture(1, 1251)), ClearingTotals.of(List.of(capture(1, 1251))));

        assertThat(ClearingCsv.sha256("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(ClearingCsv.sha256(one)).matches("[0-9a-f]{64}").isNotEqualTo(ClearingCsv.sha256(other));
    }

    @Test
    void a_line_has_a_positive_amount_and_a_refund_id_only_for_a_refund() {
        assertThatThrownBy(() -> capture(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClearingLine(1, ClearingLineType.REFUND, TX, null, "BANK_A", "M", "453210******0011",
                10, "MAD", Instant.now(), null)).isInstanceOf(IllegalArgumentException.class);
    }
}
