package org.example.server;

import org.example.model.Contact;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Проверка SSE на настоящем порту: MockMvc не умеет держать потоковое соединение открытым,
 * поэтому поднимаем сервер и читаем поток тем же {@link HttpClient}, что и клиент ЛР6.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EventStreamTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @LocalServerPort
    private int port;

    @Autowired
    private ContactService service;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    @Test
    void streamsCreatedEventToSubscriber() throws Exception {
        service.clear();
        BlockingQueue<String> lines = subscribe(null);
        awaitLineStartingWith(lines, ":", TIMEOUT);

        HttpResponse<String> created = http.send(createRequest("Стрим Тест"), HttpResponse.BodyHandlers.ofString());
        assertEquals(201, created.statusCode());

        String event = awaitLineStartingWith(lines, "event:", TIMEOUT);
        assertTrue(event.contains("created"), "ожидали event:created, получили " + event);
        String data = awaitLineStartingWith(lines, "data:", TIMEOUT);
        assertTrue(data.contains("Стрим Тест"), "в данных события должен быть созданный контакт");
        assertTrue(data.contains("\"affected\":1"));
    }

    @Test
    void replaysMissedEventsFromLastEventIdHeader() throws Exception {
        service.clear();
        long before = service.eventLog().currentRevision();
        service.add(new Contact("Догон Один", "+7", "one@local", "ООО"));
        service.add(new Contact("Догон Два", "+7", "two@local", "ООО"));

        BlockingQueue<String> lines = subscribe(Long.toString(before));

        String first = awaitLineStartingWith(lines, "data:", TIMEOUT);
        assertTrue(first.contains("Догон Один"));
        String second = awaitLineStartingWith(lines, "data:", TIMEOUT);
        assertTrue(second.contains("Догон Два"));
    }

    @Test
    void historyEndpointIsEmptyWhenNothingHappened() throws Exception {
        service.clear();
        long before = service.eventLog().currentRevision();
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(uri("/api/events/history?since=" + before)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertEquals("[]", response.body());
    }

    private BlockingQueue<String> subscribe(String lastEventId) throws Exception {
        BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri("/api/events"))
                .header("Accept", "text/event-stream")
                .GET();
        if (lastEventId != null) {
            builder.header("Last-Event-ID", lastEventId);
        }
        HttpResponse<Stream<String>> response = http.send(builder.build(),
                HttpResponse.BodyHandlers.ofLines());
        assertEquals(200, response.statusCode());
        Thread reader = new Thread(() -> {
            try {
                response.body().forEach(lines::add);
            } catch (RuntimeException ignored) {
                // поток закрыли после проверки — это ожидаемо
            }
        }, "sse-reader");
        reader.setDaemon(true);
        reader.start();
        return lines;
    }

    private HttpRequest createRequest(String name) {
        String body = "{\"type\":\"corporate\",\"name\":\"" + name + "\",\"phone\":\"+7900\","
                + "\"email\":\"s@local\",\"organization\":\"НГТУ\",\"position\":\"инженер\","
                + "\"internalNumber\":\"101\"}";
        return HttpRequest.newBuilder(uri("/api/contacts"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String awaitLineStartingWith(BlockingQueue<String> lines, String prefix, Duration timeout)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            String line = lines.poll(200, TimeUnit.MILLISECONDS);
            if (line != null && line.startsWith(prefix)) {
                return line;
            }
        }
        fail("не дождались строки SSE с префиксом " + prefix);
        return "";
    }
}
