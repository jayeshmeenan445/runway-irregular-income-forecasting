
package com.runway.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.Test;

class StatementParserTest {

    private final StatementParser parser = new StatementParser();

    @Test
    void parsesCsvHeadersAndQuotedCommas() {
        ParsedStatement result = parser.parseCsv(
                "Date,Description,Amount\n"
                        + "2026-12-01,\"Cafe, downtown\",125.50\n");

        assertThat(result.headers())
                .containsExactly("Date", "Description", "Amount");
        assertThat(result.rows()).hasSize(1);
        assertThat(result.rows().getFirst())
                .containsExactly("2026-12-01", "Cafe, downtown", "125.50");
        assertThat(result.sourceType()).isEqualTo("CSV");
    }

    @Test
    void rejectsCsvWithoutDataRows() {
        assertThatThrownBy(() -> parser.parseCsv(
                "Date,Description,Amount\n"))
                .isInstanceOf(StatementParseException.class)
                .hasMessageContaining("No tabular rows");
    }

    @Test
    void rejectsFilesWithMoreThanTenThousandRows() {
        StringBuilder csv = new StringBuilder(
                "Date,Description,Amount\n");

        for (int i = 0; i < 10001; i++) {
            csv.append("2026-12-01,Sample,1.00\n");
        }

        assertThatThrownBy(() -> parser.parseCsv(csv.toString()))
                .isInstanceOf(StatementParseException.class)
                .hasMessageContaining("10,000-row");
    }

    @Test
    void removesUtf8BomFromFirstCsvHeader() {
        ParsedStatement result = parser.parseCsv(
                "\uFEFFDate,Description,Amount\n"
                        + "2026-12-01,Salary,25000.00\n");

        assertThat(result.headers())
                .containsExactly("Date", "Description", "Amount");

        assertThat(result.rows()).hasSize(1);
        assertThat(result.rows().getFirst())
                .containsExactly("2026-12-01", "Salary", "25000.00");
    }

    @Test
    void ignoresBlankRowsBetweenTransactions() {
        ParsedStatement result = parser.parseCsv(
                "Date,Description,Amount\n"
                        + "2026-12-01,Salary,25000.00\n"
                        + "\n"
                        + "2026-12-02,Groceries,-500.00\n");

        assertThat(result.rows()).hasSize(2);

        assertThat(result.rows().get(0))
                .containsExactly("2026-12-01", "Salary", "25000.00");

        assertThat(result.rows().get(1))
                .containsExactly("2026-12-02", "Groceries", "-500.00");
    }

    @Test
    void parsesQuotedFieldsContainingNewlines() {
        ParsedStatement result = parser.parseCsv(
                "Date,Description,Amount\n"
                        + "2026-12-01,\"Online payment\nReference 123\",500.00\n");

        assertThat(result.rows()).hasSize(1);
        assertThat(result.rows().getFirst())
                .containsExactly(
                        "2026-12-01",
                        "Online payment\nReference 123",
                        "500.00");
    }

    @Test
    void rejectsCsvWithBlankHeaders() {
        assertThatThrownBy(() -> parser.parseCsv(
                "Date,,Amount\n"
                        + "2026-12-01,Salary,25000.00\n"))
                .isInstanceOf(StatementParseException.class);
    }
}
