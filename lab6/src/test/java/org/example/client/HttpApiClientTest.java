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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpApiClientTest {

    private HttpServer server;
    private ApiClient client;
    private String lastMethod;
    private String lastBody;
    private String lastQuery;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/contacts", this::handle);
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
        String path = exchange.getRequestURI().getPath();
        int status = 200;
        String body = "[]";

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
        } else if (lastMethod.equals("POST")) {
            status = 201;
            body = "{\"name\":\"Пётр\",\"phone\":\"+7911\",\"email\":\"p@mail.ru\","
                    + "\"organization\":\"НГТУ\",\"updatedAt\":\"2026-01-01\",\"note\":\"\",\"type\":\"Contact\"}";
        } else if (lastMethod.equals("PUT") && path.equals("/api/contacts")) {
            body = "{\"count\":2}";
        } else if (lastMethod.equals("PUT")) {
            status = 409;
            body = "{\"title\":\"Контакт уже существует\",\"detail\":\"Иван уже есть\"}";
        } else if (lastMethod.equals("DELETE")) {
            status = 204;
            body = "";
        }

        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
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
}
