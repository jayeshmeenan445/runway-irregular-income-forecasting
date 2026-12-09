package com.runway.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class StatementParserTest {

    private static final String CSV_CONTENT =
            "Date,Description,Amount\n"
                    + "2026-12-01,Salary,25000.00\n";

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

    @Test
    void parsesValidUtf8CsvUpload() {
        MockMultipartFile file = csvFile(
                CSV_CONTENT.getBytes(StandardCharsets.UTF_8));

        ParsedStatement result = parser.parse(file);

        assertThat(result.headers())
                .containsExactly("Date", "Description", "Amount");
        assertThat(result.rows()).hasSize(1);
    }

    @Test
    void rejectsCsvWithMalformedUtf8() {
        byte[] invalidUtf8 = {
                'D', 'a', 't', 'e', ',', 'D', 'e', 's', 'c', ',', 'A', 'm', 't', '\n',
                (byte) 0xC3, (byte) 0x28
        };

        assertThatThrownBy(() -> parser.parse(csvFile(invalidUtf8)))
                .isInstanceOf(StatementParseException.class)
                .hasMessageContaining("valid UTF-8");
    }

    @Test
    void rejectsCsvLargerThanFiveMegabytes() {
        byte[] oversized = new byte[5 * 1024 * 1024 + 1];

        assertThatThrownBy(() -> parser.parse(csvFile(oversized)))
                .isInstanceOf(StatementParseException.class)
                .hasMessageContaining("5 MB");
    }

    @Test
    void rejectsPdfContentWithCsvExtension() {
        byte[] pdfLike = "%PDF-1.7".getBytes(StandardCharsets.US_ASCII);
        MockMultipartFile file = new MockMultipartFile(
                "file", "statement.csv", "text/csv", pdfLike);

        assertThatThrownBy(() -> parser.parse(file))
                .isInstanceOf(StatementParseException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    void rejectsFileWithoutPdfSignature() {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "statement.pdf",
                "application/pdf",
                "not a PDF document".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> parser.parse(file))
                .isInstanceOf(StatementParseException.class)
                .hasMessageContaining("valid PDF");
    }

    @Test
    void rejectsPdfWithMoreThanOneHundredPages() throws IOException {
        byte[] pdfBytes;

        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            for (int page = 0; page < 101; page++) {
                document.addPage(new PDPage());
            }

            document.save(output);
            pdfBytes = output.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
                "file", "statement.pdf", "application/pdf", pdfBytes);

        assertThatThrownBy(() -> parser.parse(file))
                .isInstanceOf(StatementParseException.class)
                .hasMessageContaining("100-page");
    }

    private MockMultipartFile csvFile(byte[] bytes) {
        return new MockMultipartFile(
                "file", "statement.csv", "text/csv", bytes);
    }
}
