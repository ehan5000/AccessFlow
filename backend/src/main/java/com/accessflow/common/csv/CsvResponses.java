package com.accessflow.common.csv;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;

public final class CsvResponses {

    /** Hard ceiling on exported rows so a single request cannot exhaust memory. */
    public static final int MAX_EXPORT_ROWS = 10_000;

    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private CsvResponses() {
    }

    public static ResponseEntity<byte[]> attachment(String baseName, String csv, Clock clock) {
        String fileName = baseName + "-" + LocalDate.now(clock) + ".csv";
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
