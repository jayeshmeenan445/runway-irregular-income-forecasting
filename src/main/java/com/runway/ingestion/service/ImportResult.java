package com.runway.ingestion.service;

public record ImportResult(int totalRows, int importedRows, int skippedRows, int errorRows, boolean duplicateFile) { }
