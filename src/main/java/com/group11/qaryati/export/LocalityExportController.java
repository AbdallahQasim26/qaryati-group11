package com.group11.qaryati.export;

import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.export.LocalityExportDtos.ExportPage;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1/villages")
public class LocalityExportController {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // Hold the permit through the servlet write so slow downloads cannot accumulate buffers.
    private final Semaphore activeExports = new Semaphore(2);
    private final LocalityExportService service;
    private final LocalityExportCsvWriter csvWriter = new LocalityExportCsvWriter();

    public LocalityExportController(LocalityExportService service) {
        this.service = service;
    }

    @GetMapping("/export")
    public void export(
            @RequestParam(name = "format", defaultValue = "json") String format,
            @RequestParam(name = "name", required = false) String name,
            @RequestParam(name = "governorate", required = false) String governorate,
            @RequestParam(name = "categories", required = false) String categories,
            @RequestParam(name = "limit", defaultValue = "1000") int limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset,
            HttpServletResponse response) throws IOException {
        String normalizedFormat = format == null ? "" : format.trim().toLowerCase(Locale.ROOT);
        if (!normalizedFormat.equals("json") && !normalizedFormat.equals("csv")) {
            throw new ValidationException("Invalid export format (json, csv)");
        }
        if (!activeExports.tryAcquire()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, "1");
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Exports are busy; retry shortly");
        }
        try {
            ExportPage page = service.export(name, governorate, categories, limit, offset);
            var body = new BoundedExportBuffer();
            boolean csv = normalizedFormat.equals("csv");
            try {
                if (csv) csvWriter.write(page, body);
                else JSON.writeValue(body, page);
            } catch (RuntimeException ex) {
                // Jackson may wrap exceptions raised by the output buffer.
                if (body.limitExceeded()) throw ExportSizeBudget.tooLarge();
                throw ex;
            }
            response.setContentType(csv ? new MediaType("text", "csv", StandardCharsets.UTF_8).toString()
                    : MediaType.APPLICATION_JSON_VALUE);
            response.setContentLength(body.size());
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename("qaryati-localities." + normalizedFormat,
                            StandardCharsets.UTF_8).build().toString());
            response.setHeader("X-Export-Count", Integer.toString(page.count()));
            response.setHeader("X-Export-Has-More", Boolean.toString(page.hasMore()));
            body.writeTo(response.getOutputStream());
            response.flushBuffer();
        } finally {
            activeExports.release();
        }
    }
}
