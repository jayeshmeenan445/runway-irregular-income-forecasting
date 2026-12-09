package com.runway.ingestion.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class StatementParser {

    private static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_PDF_PAGES = 100;
    private static final int PDF_HEADER_SEARCH_BYTES = 1024;
    private static final int MAX_ROWS = 10_000;

    public ParsedStatement parse(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new StatementParseException(
                    "Choose a statement file first.");
        }

        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new StatementParseException(
                    "The statement exceeds the 5 MB upload limit.");
        }

        String filename = file.getOriginalFilename() == null
                ? "statement"
                : file.getOriginalFilename();

        String lower = filename.toLowerCase(Locale.ROOT);

        try {
            byte[] bytes = file.getBytes();

            // Enforce the limit against the actual bytes as well as metadata.
            if (bytes.length == 0) {
                throw new StatementParseException(
                        "Choose a statement file first.");
            }

            if (bytes.length > MAX_FILE_SIZE_BYTES) {
                throw new StatementParseException(
                        "The statement exceeds the 5 MB upload limit.");
            }

            if (lower.endsWith(".csv")) {
                if (hasPdfSignature(bytes)) {
                    throw new StatementParseException(
                            "The file content does not match the CSV extension.");
                }

                return parseCsv(decodeUtf8(bytes));
            }

            if (lower.endsWith(".pdf")) {
                if (!hasPdfSignature(bytes)) {
                    throw new StatementParseException(
                            "The file is not a valid PDF document.");
                }

                return parsePdf(bytes);
            }

            throw new StatementParseException(
                    "Only CSV and text-based PDF files are supported.");

        } catch (IOException exception) {
            throw new StatementParseException(
                    "The statement could not be read.", exception);
        }
    }

    private String decodeUtf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw new StatementParseException(
                    "The CSV file must use valid UTF-8 text.", exception);
        }
    }

    private boolean hasPdfSignature(byte[] bytes) {
        byte[] signature = {'%', 'P', 'D', 'F', '-'};
        int searchLimit = Math.min(bytes.length, PDF_HEADER_SEARCH_BYTES);

        for (int offset = 0; offset <= searchLimit - signature.length; offset++) {
            boolean matches = true;

            for (int index = 0; index < signature.length; index++) {
                if (bytes[offset + index] != signature[index]) {
                    matches = false;
                    break;
                }
            }

            if (matches) {
                return true;
            }
        }

        return false;
    }

    ParsedStatement parseCsv(String content) {
        if (content == null || content.isBlank()) {
            throw new StatementParseException(
                    "No tabular rows were found in this CSV file.");
        }

        // Remove UTF-8 BOM if present.
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }

        if (content.indexOf('\0') >= 0) {
            throw new StatementParseException(
                    "The CSV contains invalid binary content.");
        }

        List<List<String>> records = parseCsvRecords(content);

        if (records.isEmpty()) {
            throw new StatementParseException(
                    "No tabular rows were found in this CSV file.");
        }

        // First record contains the column headers.
        List<String> headers = records.get(0).stream()
                .map(String::trim)
                .toList();

        validateHeaders(headers);

        List<List<String>> rows = new ArrayList<>();

        // Remaining records contain transaction data.
        for (int recordIndex = 1;
             recordIndex < records.size();
             recordIndex++) {

            List<String> record = records.get(recordIndex);

            if (record.size() > headers.size()) {
                throw new StatementParseException(
                        "A CSV row contains more columns than the header.");
            }

            List<String> values = new ArrayList<>();

            for (int i = 0; i < headers.size(); i++) {
                String value = i < record.size()
                        ? record.get(i)
                        : "";

                values.add(value.trim());
            }

            // Ignore completely blank rows.
            if (values.stream().anyMatch(value -> !value.isBlank())) {
                rows.add(values);

                if (rows.size() > MAX_ROWS) {
                    throw new StatementParseException(
                            "The statement exceeds the 10,000-row import limit.");
                }
            }
        }

        if (rows.isEmpty()) {
            throw new StatementParseException(
                    "No tabular rows were found in this CSV file.");
        }

        return new ParsedStatement(headers, rows, "CSV");
    }

    private List<List<String>> parseCsvRecords(String content) {
        List<List<String>> records = new ArrayList<>();
        List<String> currentRecord = new ArrayList<>();
        StringBuilder currentField = new StringBuilder();

        boolean insideQuotes = false;
        boolean afterClosingQuote = false;
        boolean fieldStarted = false;
        boolean rowStarted = false;

        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);

            if (insideQuotes) {
                if (c == '"') {
                    // Two consecutive quotes represent one literal quote.
                    if (i + 1 < content.length()
                            && content.charAt(i + 1) == '"') {

                        currentField.append('"');
                        i++;

                    } else {
                        insideQuotes = false;
                        afterClosingQuote = true;
                    }

                } else {
                    // Preserve commas and line breaks inside quoted fields.
                    currentField.append(c);
                }

                continue;
            }

            if (afterClosingQuote) {
                if (c == ',') {
                    currentRecord.add(currentField.toString());
                    currentField.setLength(0);

                    afterClosingQuote = false;
                    fieldStarted = false;
                    rowStarted = true;

                } else if (c == '\n' || c == '\r') {
                    currentRecord.add(currentField.toString());
                    records.add(currentRecord);

                    currentRecord = new ArrayList<>();
                    currentField.setLength(0);

                    afterClosingQuote = false;
                    fieldStarted = false;
                    rowStarted = false;

                    // Treat CRLF as one line ending.
                    if (c == '\r'
                            && i + 1 < content.length()
                            && content.charAt(i + 1) == '\n') {
                        i++;
                    }

                } else if (Character.isWhitespace(c)) {
                    // Allow spaces after a closing quote.
                    continue;

                } else {
                    throw new StatementParseException(
                            "The CSV contains invalid characters after a closing quote.");
                }

                continue;
            }

            if (c == ',') {
                currentRecord.add(currentField.toString());
                currentField.setLength(0);

                fieldStarted = false;
                rowStarted = true;

            } else if (c == '\n' || c == '\r') {
                currentRecord.add(currentField.toString());
                records.add(currentRecord);

                currentRecord = new ArrayList<>();
                currentField.setLength(0);

                fieldStarted = false;
                rowStarted = false;

                // Treat CRLF as one line ending.
                if (c == '\r'
                        && i + 1 < content.length()
                        && content.charAt(i + 1) == '\n') {
                    i++;
                }

            } else if (c == '"') {
                if (fieldStarted || currentField.length() > 0) {
                    throw new StatementParseException(
                            "The CSV contains an unexpected quote inside an unquoted field.");
                }

                insideQuotes = true;
                fieldStarted = true;

            } else {
                currentField.append(c);
                fieldStarted = true;
            }
        }

        if (insideQuotes) {
            throw new StatementParseException(
                    "The CSV contains an unterminated quoted field.");
        }

        // Add the final record when the file does not end with a newline.
        if (afterClosingQuote
                || fieldStarted
                || rowStarted
                || currentField.length() > 0) {

            currentRecord.add(currentField.toString());
            records.add(currentRecord);
        }

        return records;
    }

    private void validateHeaders(List<String> headers) {
        if (headers.isEmpty()) {
            throw new StatementParseException(
                    "The CSV contains an empty header row.");
        }

        Set<String> uniqueHeaders = new HashSet<>();

        for (String header : headers) {
            if (header == null || header.isBlank()) {
                throw new StatementParseException(
                        "The CSV contains an empty column header.");
            }

            String normalized = header.toLowerCase(Locale.ROOT);

            if (!uniqueHeaders.add(normalized)) {
                throw new StatementParseException(
                        "The CSV contains duplicate column headers.");
            }
        }
    }

    private ParsedStatement parsePdf(byte[] bytes) {
        try (var document = Loader.loadPDF(bytes)) {

            if (document.getNumberOfPages() > MAX_PDF_PAGES) {
                throw new StatementParseException(
                        "The PDF exceeds the 100-page import limit.");
            }

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(1);
            stripper.setEndPage(document.getNumberOfPages());

            String text = stripper.getText(document);

            List<String> lines = text.lines()
                    .map(String::trim)
                    .filter(line -> !line.isBlank())
                    .toList();

            List<List<String>> table = new ArrayList<>();

            for (String line : lines) {
                String[] cells = line.contains("\t")
                        ? line.split("\\t")
                        : line.split("\\s{2,}");

                if (cells.length < 2) {
                    continue;
                }

                List<String> row = Arrays.stream(cells)
                        .map(String::trim)
                        .toList();

                // Ignore rows consisting only of separator characters.
                if (isSeparatorRow(row)) {
                    continue;
                }

                table.add(row);

                if (table.size() > MAX_ROWS + 1) {
                    throw new StatementParseException(
                            "The PDF exceeds the 10,000-row import limit.");
                }
            }

            if (table.size() < 2) {
                throw new StatementParseException(
                        "This PDF does not contain an extractable text table. "
                                + "Scanned/image-only PDFs are not supported.");
            }

            List<String> headers = table.get(0);
            validateHeaders(headers);

            List<List<String>> rows = new ArrayList<>(
                    table.subList(1, table.size()));

            // Remove repeated header rows within the extracted table.
            rows.removeIf(row -> isHeaderRow(row, headers));

            if (rows.isEmpty()) {
                throw new StatementParseException(
                        "No transaction rows were found in this PDF.");
            }

            return new ParsedStatement(headers, rows, "PDF");

        } catch (StatementParseException exception) {
            throw exception;

        } catch (IOException exception) {
            throw new StatementParseException(
                    "The PDF file could not be read.", exception);
        }
    }

    private boolean isSeparatorRow(List<String> cells) {
        return !cells.isEmpty()
                && cells.stream().allMatch(cell ->
                cell.isBlank()
                        || cell.matches("[-_=|+:.\\s]+"));
    }

    private boolean isHeaderRow(
            List<String> row,
            List<String> headers) {

        if (row.size() != headers.size()) {
            return false;
        }

        for (int i = 0; i < headers.size(); i++) {
            if (!row.get(i).trim()
                    .equalsIgnoreCase(headers.get(i).trim())) {
                return false;
            }
        }

        return true;
    }
}
