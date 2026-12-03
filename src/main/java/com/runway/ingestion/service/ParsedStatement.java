package com.runway.ingestion.service;

import java.util.List;

public record ParsedStatement(
        List<String> headers,
        List<List<String>> rows,
        String sourceType
) {
    public ParsedStatement {
        headers = List.copyOf(headers);
        rows = rows.stream().map(List::copyOf).toList();
    }
}
