package com.group11.qaryati.export;

import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.export.LocalityExportDtos.ExportPage;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1/villages")
public class LocalityExportController {
    private static final int MAX_RESPONSE_BYTES = 10 * 1024 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final LocalityExportService service;
    private final LocalityExportCsvWriter csvWriter = new LocalityExportCsvWriter();

    public LocalityExportController(LocalityExportService service) {
        this.service = service;
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
            @RequestParam(name = "format", defaultValue = "json") String format,
            @RequestParam(name = "name", required = false) String name,
            @RequestParam(name = "governorate", required = false) String governorate,
            @RequestParam(name = "categories", required = false) String categories,
            @RequestParam(name = "limit", defaultValue = "1000") int limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        String normalizedFormat = format == null ? "" : format.trim().toLowerCase(Locale.ROOT);
        if (!normalizedFormat.equals("json") && !normalizedFormat.equals("csv")) {
            throw new ValidationException("Invalid export format (json, csv)");
        }
        ExportPage page = service.export(name, governorate, categories, limit, offset);
        byte[] body;
        MediaType contentType;
        String filename;
        if (normalizedFormat.equals("csv")) {
            body = csvWriter.write(page);
            contentType = new MediaType("text", "csv", StandardCharsets.UTF_8);
            filename = "qaryati-localities.csv";
        } else {
            try {
                body = JSON.writeValueAsBytes(page);
            } catch (RuntimeException ex) {
                throw new IllegalStateException("Could not serialize locality export", ex);
            }
            contentType = MediaType.APPLICATION_JSON;
            filename = "qaryati-localities.json";
        }
        if (body.length > MAX_RESPONSE_BYTES) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE, "Export exceeds the 10 MiB response limit");
        }
        return ResponseEntity.ok()
                .contentType(contentType)
                .contentLength(body.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .header("X-Export-Count", Integer.toString(page.count()))
                .header("X-Export-Has-More", Boolean.toString(page.hasMore()))
                .body(body);
    }
}
