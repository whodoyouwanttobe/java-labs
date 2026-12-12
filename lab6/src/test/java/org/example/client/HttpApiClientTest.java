package org.example.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpApiClientTest {

    private static final String JSON = "application/json";

    private HttpServer server;
    private ApiClient client;
    private String lastMethod;
    private String lastBody;
    private String lastQuery;
    private String lastContentType;
    private String lastIfMatch;
    private String lastEventId;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/contacts", this::handle);
        server.createContext("/api/export", this::handle);
        server.createContext("/api/import", this::handle);
        server.createContext("/api/events", this::handle);
        server.start();
        client = new HttpApiClient("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        lastMethod = exchange.getRequestMethod();
        lastQuery = exchange.getRequestURI().getQuery();
        lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        lastContentType = exchange.getRequestHeaders().getFirst("Content-Type");
        lastIfMatch = exchange.getRequestHeaders().getFirst("If-Match");
        lastEventId = exchange.getRequestHeaders().getFirst("Last-Event-ID");
        String path = exchange.getRequestURI().getPath();

        if (path.equals("/api/events")) {
            streamEvents(exchange);
            return;
        }
        if (path.equals("/api/events/revision")) {
            respond(exchange, 200, JSON, "{\"revision\":5}");
            return;
        }
        if (path.equals("/api/events/history")) {
            respond(exchange, 200, JSON, "[{\"id\":5,\"at\":\"2026-12-12T10:00:00Z\","
                    + "\"kind\":\"CREATED\",\"name\":\"Иван\",\"affected\":1}]");
            return;
        }

        int status = 200;
        String body = "[]";
        byte[] rawResponse = null;
        String contentType = JSON;
        String etag = "\"abc\"";

        if (lastMethod.equals("GET") && path.equals("/api/contacts")) {
            body = "[{\"name\":\"Иван\",\"phone\":\"+7900\",\"email\":\"i@mail.ru\","
                    + "\"organization\":\"НГТУ\",\"updatedAt\":\"2026-01-01\",\"note\":\"\",\"type\":\"Contact\"}]";
        } else if (lastMethod.equals("GET")) {
            if (path.endsWith("%D0%98%D0%B2%D0%B0%D0%BD") || path.endsWith("Иван")) {
                body = "{\"name\":\"Иван\",\"phone\":\"+7900\",\"email\":\"i@mail.ru\","
                        + "\"organization\":\"НГТУ\",\"updatedAt\":\"2026-01-01\",\"note\":\"\",\"type\":\"Corporate\"}";
            } else {
                status = 404;
                body = "{\"detail\":\"нет такого\"}";
            }
        } else if (lastMethod.equals("POST") && path.equals("/api/export")) {
            if (lastQuery != null && lastQuery.contains("version=99")) {
                status = 400;
                body = "{\"title\":\"Некорректный запрос\",\"detail\":\"Версия должна быть от 1 до 3\"}";
            } else {
                rawResponse = "JSON-FILE".getBytes(StandardCharsets.UTF_8);
                contentType = "application/octet-stream";
            }
        } else if (lastMethod.equals("POST") && path.equals("/api/import")) {
            if (lastBody.contains("future")) {
                status = 422;
                body = "{\"title\":\"Файл новее схемы сервера\","
                        + "\"detail\":\"Файл версии 99 новее поддерживаемой 3\"}";
            } else {
                body = "{\"count\":2}";
            }
        } else if (lastMethod.equals("POST")) {
            status = 201;
            body = "{\"name\":\"Пётр\",\"phone\":\"+7911\",\"email\":\"p@mail.ru\","
                    + "\"organization\":\"НГТУ\",\"updatedAt\":\"2026-01-01\",\"note\":\"\",\"type\":\"Contact\"}";
        } else if (lastMethod.equals("PUT") && path.equals("/api/contacts")) {
            body = "{\"count\":2}";
        } else if (lastMethod.equals("PUT")) {
            if ("\"stale\"".equals(lastIfMatch)) {
                status = 412;
                etag = null;
                body = "{\"title\":\"Контакт изменён\",\"status\":412,"
                        + "\"detail\":\"Контакт 'Иван' уже изменён другим клиентом\","
                        + "\"current\":{\"name\":\"Иван\",\"phone\":\"+7000\",\"email\":\"i@mail.ru\","
                        + "\"organization\":\"НГТУ\",\"updatedAt\":\"2026-02-02\",\"note\":\"\","
                        + "\"type\":\"Corporate\",\"position\":\"инженер\",\"internalNumber\":\"999\"}}";
            } else if (lastIfMatch != null) {
                body = "{\"name\":\"Иван\",\"phone\":\"+7900\",\"email\":\"i@mail.ru\","
                        + "\"organization\":\"НГТУ\",\"updatedAt\":\"2026-01-01\",\"note\":\"\","
                        + "\"type\":\"Corporate\",\"position\":\"инженер\",\"internalNumber\":\"202\"}";
            } else {
                status = 409;
                body = "{\"title\":\"Контакт уже существует\",\"detail\":\"Иван уже есть\"}";
            }
        } else if (lastMethod.equals("DELETE")) {
            status = 204;
            body = "";
        }

        if (etag != null && status == 200) {
            exchange.getResponseHeaders().add("ETag", etag);
        }
        byte[] bytes = rawResponse != null ? rawResponse : body.getBytes(StandardCharsets.UTF_8);
        respondBytes(exchange, status, contentType, bytes);
    }

    private void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        respondBytes(exchange, status, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    private void respondBytes(HttpExchange exchange, int status, String contentType, byte[] bytes)
            throws IOException {
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** SSE: комментарий сбрасывает заголовки, затем уходит одно событие; соединение живёт 200 мс. */
    private void streamEvents(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        String frame = ":connected\n\n"
                + "id:7\nevent:created\n"
                + "data:{\"id\":7,\"at\":\"2026-12-12T10:00:00Z\",\"kind\":\"CREATED\",\"name\":\"Иван\","
                + "\"after\":{\"name\":\"Иван\",\"phone\":\"+7900\",\"email\":\"i@mail.ru\","
                + "\"organization\":\"НГТУ\",\"updatedAt\":\"2026-01-01\",\"note\":\"\",\"type\":\"Contact\"},"
                + "\"affected\":1}\n\n";
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(frame.getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                Thread.sleep(200);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test
    void findAllParsesList() {
        List<ContactDto> contacts = client.findAll("", 100);

        assertEquals(1, contacts.size());
        assertEquals("Иван", contacts.get(0).name());
        assertEquals("Contact", contacts.get(0).type());
        assertTrue(lastQuery.contains("limit=100"));
    }

    @Test
    void findByKeyReturnsEmptyOn404() {
        assertTrue(client.findByKey("Никого").isEmpty());
        assertTrue(client.findByKey("Иван").isPresent());
    }

    @Test
    void createSendsPostWithJsonBody() {
        ContactDto created = client.create(new ContactDto("Corporate", "Пётр", "+7911",
                "p@mail.ru", "НГТУ", "инженер", "123", null, null));

        assertEquals("Пётр", created.name());
        assertEquals("POST", lastMethod);
        assertTrue(lastBody.contains("\"type\":\"corporate\""));
        assertFalse(lastBody.contains("updatedAt"));
    }

    @Test
    void updateThrowsApiExceptionWithStatusAndDetail() {
        ApiException error = assertThrows(ApiException.class,
                () -> client.update("Иван", new ContactDto("Contact", "Иван", "+7900", "i@mail.ru",
                        "НГТУ", null, null, null, null)));

        assertEquals(409, error.getStatus());
        assertEquals("Иван уже есть", error.getMessage());
        assertFalse(error.isNetworkError());
    }

    @Test
    void deleteAcceptsNoContent() {
        client.delete("Иван");

        assertEquals("DELETE", lastMethod);
    }

    @Test
    void replaceAllSendsPutWithArray() {
        int count = client.replaceAll(List.of(
                new ContactDto("Contact", "А", "+1", "a@a", "о", null, null, null, null),
                new ContactDto("Contact", "Б", "+2", "b@b", "о", null, null, null, null)));

        assertEquals(2, count);
        assertEquals("PUT", lastMethod);
        assertTrue(lastBody.startsWith("["));
    }

    @Test
    void unreachableServerGivesNetworkError() {
        ApiClient dead = new HttpApiClient("http://127.0.0.1:1");
        ApiException error = assertThrows(ApiException.class, () -> dead.findAll("", 10));

        assertTrue(error.isNetworkError());
        assertTrue(error.getMessage().startsWith("Сервер недоступен"));
    }

    @Test
    void optionalUtf8NameIsEncoded() {
        Optional<ContactDto> found = client.findByKey("Иван");

        assertTrue(found.isPresent());
        assertTrue(lastQuery == null || !lastQuery.contains("Иван"));
    }

    @Test
    void exportRequestsFileAndReturnsBytes() {
        byte[] bytes = client.export("json", 2);

        assertEquals("POST", lastMethod);
        assertTrue(lastQuery.contains("format=json"));
        assertTrue(lastQuery.contains("version=2"));
        assertArrayEquals("JSON-FILE".getBytes(StandardCharsets.UTF_8), bytes);
    }

    @Test
    void exportRejectsUnsupportedVersionWithProblemDetail() {
        ApiException error = assertThrows(ApiException.class, () -> client.export("json", 99));

        assertEquals(400, error.getStatus());
        assertEquals("Версия должна быть от 1 до 3", error.getMessage());
        assertFalse(error.isNetworkError());
    }

    @Test
    void importSendsFileAsOctetStreamAndReadsCount() {
        int count = client.importFile("file-bytes".getBytes(StandardCharsets.UTF_8), "json");

        assertEquals(2, count);
        assertEquals("POST", lastMethod);
        assertEquals("application/octet-stream", lastContentType);
        assertEquals("file-bytes", lastBody);
        assertTrue(lastQuery.contains("format=json"));
    }

    @Test
    void importWithoutFormatLetsServerDetect() {
        client.importFile("file-bytes".getBytes(StandardCharsets.UTF_8), null);

        assertTrue(lastQuery == null || !lastQuery.contains("format="));
    }

    @Test
    void importFromFutureVersionGivesUnprocessable() {
        ApiException error = assertThrows(ApiException.class,
                () -> client.importFile("future-version".getBytes(StandardCharsets.UTF_8), "json"));

        assertEquals(422, error.getStatus());
        assertEquals("Файл версии 99 новее поддерживаемой 3", error.getMessage());
    }

    @Test
    void findVersionedExposesEtag() {
        ApiClient.VersionedContact versioned = client.findVersioned("Иван").orElseThrow();

        assertEquals("\"abc\"", versioned.etag());
        assertEquals("+7900", versioned.contact().phone());
    }

    @Test
    void updateSendsIfMatchHeader() {
        client.update("Иван", dto("Иван"), "\"abc\"");

        assertEquals("\"abc\"", lastIfMatch);
        assertEquals("PUT", lastMethod);
    }

    @Test
    void staleIfMatchGives412WithCurrentContact() {
        ApiException error = assertThrows(ApiException.class,
                () -> client.update("Иван", dto("Иван"), "\"stale\""));

        assertEquals(412, error.getStatus());
        assertTrue(error.isConflict());
        assertNotNull(error.getCurrent());
        assertEquals("+7000", error.getCurrent().phone());
        assertEquals("999", error.getCurrent().internalNumber());
    }

    @Test
    void revisionAndHistoryAreRead() {
        assertEquals(5, client.revision());

        List<ContactEventDto> events = client.history(4);

        assertEquals(1, events.size());
        assertEquals("CREATED", events.get(0).kind());
        assertEquals("Иван", events.get(0).name());
        assertTrue(lastQuery.contains("since=4"));
    }

    @Test
    void sseSubscriptionDeliversEventAndSendsLastEventId() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        AtomicReference<ContactEventDto> event = new AtomicReference<>();

        try (EventSubscription subscription = client.subscribeEvents(6,
                value -> {
                    event.set(value);
                    received.countDown();
                },
                () -> { },
                error -> { })) {
            assertTrue(received.await(5, TimeUnit.SECONDS), "SSE-событие не пришло");
        }

        assertEquals(7, event.get().id());
        assertEquals("CREATED", event.get().kind());
        assertEquals("6", lastEventId);
    }

    private static ContactDto dto(String name) {
        return new ContactDto("Corporate", name, "+7900", "i@mail.ru", "НГТУ", "инженер", "202", null, null);
    }
}
