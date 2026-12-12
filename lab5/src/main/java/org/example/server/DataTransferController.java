package org.example.server;

import org.example.io.SerializationException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/** Сериализация из ЛР3 как сервис: экспорт отдаёт файл, импорт принимает его тело. */
@RestController
@RequestMapping("/api")
public class DataTransferController {

    private final ContactService service;

    public DataTransferController(ContactService service) {
        this.service = service;
    }

    @PostMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam(name = "format", defaultValue = "json") String format,
                                         @RequestParam(name = "version", required = false) Integer version)
            throws IOException {
        ContactService.ExportedFile file = service.export(format, version);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.fileName())
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(mediaType(file.format()))
                .body(file.content());
    }

    @PostMapping("/import")
    public CountResponse importFile(@RequestParam(name = "format", required = false) String format,
                                    @RequestBody byte[] content)
            throws IOException, SerializationException {
        return new CountResponse(service.importFile(content, format));
    }

    private static MediaType mediaType(String format) {
        return "json".equals(format) ? MediaType.APPLICATION_JSON : MediaType.APPLICATION_OCTET_STREAM;
    }
}
