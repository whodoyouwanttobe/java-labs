package org.example.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

public class HttpApiClient implements ApiClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    /** Экспорт/импорт больших файлов длится дольше обычного запроса. */
    private static final Duration TRANSFER_TIMEOUT = Duration.ofSeconds(60);
    private static final String JSON = "application/json";
    private static final String OCTET_STREAM = "application/octet-stream";
    private static final String EVENT_STREAM = "text/event-stream";
    private static final long MAX_BACKOFF_MS = 15_000;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final String baseUrl;

    public HttpApiClient(String baseUrl) {
        String trimmed = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.baseUrl = trimmed;
    }

    @Override
    public List<ContactDto> findAll(String prefix, int limit) {
        String uri = baseUrl + "/api/contacts?prefix=" + encode(prefix) + "&limit=" + limit;
        HttpResponse<String> response = send(get(uri));
        expect(response, 200);
        return readList(response.body());
    }

    @Override
    public Optional<ContactDto> findByKey(String name) {
        HttpResponse<String> response = send(get(baseUrl + "/api/contacts/" + encode(name)));
        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        expect(response, 200);
        return Optional.of(read(response.body(), ContactDto.class));
    }

    @Override
    public Optional<VersionedContact> findVersioned(String name) {
        HttpResponse<String> response = send(get(baseUrl + "/api/contacts/" + encode(name)));
        if (response.statusCode() == 404) {
            return Optional.empty();
        }
        expect(response, 200);
        String etag = response.headers().firstValue("ETag").orElse(null);
        return Optional.of(new VersionedContact(read(response.body(), ContactDto.class), etag));
    }

    @Override
    public ContactDto create(ContactDto dto) {
        HttpRequest request = base(HttpRequest.newBuilder().uri(URI.create(baseUrl + "/api/contacts")))
                .header("Content-Type", JSON)
                .POST(HttpRequest.BodyPublishers.ofString(payload(dto), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request);
        expect(response, 201, 200);
        return read(response.body(), ContactDto.class);
    }

    @Override
    public ContactDto update(String name, ContactDto dto, String etag) {
        HttpRequest.Builder builder = base(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/contacts/" + encode(name))))
                .header("Content-Type", JSON)
                .PUT(HttpRequest.BodyPublishers.ofString(payload(dto), StandardCharsets.UTF_8));
        if (etag != null) {
            builder.header("If-Match", etag);
        }
        HttpResponse<String> response = send(builder.build());
        expect(response, 200);
        return read(response.body(), ContactDto.class);
    }

    @Override
    public void delete(String name, String etag) {
        HttpRequest.Builder builder = base(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/contacts/" + encode(name))))
                .DELETE();
        if (etag != null) {
            builder.header("If-Match", etag);
        }
        expect(send(builder.build()), 204, 200);
    }

    @Override
    public int replaceAll(List<ContactDto> contacts) {
        String body = write(contacts.stream().map(this::wire).toList());
        HttpRequest request = base(HttpRequest.newBuilder().uri(URI.create(baseUrl + "/api/contacts")))
                .header("Content-Type", JSON)
                .PUT(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request);
        expect(response, 200);
        return read(response.body(), CountResponse.class).count();
    }

    @Override
    public int generate(int count) {
        HttpRequest request = base(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/contacts/generate?count=" + count)))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<String> response = send(request);
        expect(response, 200);
        return read(response.body(), CountResponse.class).count();
    }

    @Override
    public byte[] export(String format, Integer version) {
        StringBuilder uri = new StringBuilder(baseUrl)
                .append("/api/export?format=").append(encode(format));
        if (version != null) {
            uri.append("&version=").append(version);
        }
        String accept = "bin".equalsIgnoreCase(format) ? OCTET_STREAM : JSON;
        HttpRequest request = HttpRequest.newBuilder(URI.create(uri.toString()))
                .timeout(TRANSFER_TIMEOUT)
                .header("Accept", accept)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<byte[]> response = sendBytes(request);
        expectBytes(response, 200);
        return response.body();
    }

    @Override
    public int importFile(byte[] content, String format) {
        StringBuilder uri = new StringBuilder(baseUrl).append("/api/import");
        if (format != null && !format.isBlank()) {
            uri.append("?format=").append(encode(format));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(uri.toString()))
                .timeout(TRANSFER_TIMEOUT)
                .header("Content-Type", OCTET_STREAM)
                .header("Accept", JSON)
                .POST(HttpRequest.BodyPublishers.ofByteArray(content))
                .build();
        HttpResponse<String> response = send(request);
        expect(response, 200);
        return read(response.body(), CountResponse.class).count();
    }

    @Override
    public long revision() {
        HttpResponse<String> response = send(get(baseUrl + "/api/events/revision"));
        expect(response, 200);
        return read(response.body(), Revision.class).revision();
    }

    @Override
    public List<ContactEventDto> history(long since) {
        HttpResponse<String> response = send(get(baseUrl + "/api/events/history?since=" + Math.max(0, since)));
        expect(response, 200);
        try {
            return mapper.readValue(response.body(), new TypeReference<List<ContactEventDto>>() {
            });
        } catch (IOException error) {
            throw new ApiException("Не удалось разобрать журнал событий: " + error.getMessage(), error);
        }
    }

    @Override
    public EventSubscription subscribeEvents(long lastEventId, Consumer<ContactEventDto> onEvent,
                                             Runnable onOpen, Consumer<Throwable> onError) {
        SseSubscription subscription = new SseSubscription(lastEventId, onEvent, onOpen, onError);
        subscription.start();
        return subscription;
    }

    private HttpRequest.Builder base(HttpRequest.Builder builder) {
        return builder.timeout(REQUEST_TIMEOUT).header("Accept", JSON);
    }

    private HttpRequest get(String uri) {
        return base(HttpRequest.newBuilder().uri(URI.create(uri))).GET().build();
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new ApiException("Сервер недоступен: " + error.getMessage(), error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ApiException("Запрос прерван", error);
        }
    }

    private HttpResponse<byte[]> sendBytes(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException error) {
            throw new ApiException("Сервер недоступен: " + error.getMessage(), error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ApiException("Запрос прерван", error);
        }
    }

    private void expectBytes(HttpResponse<byte[]> response, int... allowed) {
        for (int code : allowed) {
            if (response.statusCode() == code) {
                return;
            }
        }
        throw new ApiException(response.statusCode(), describeBytes(response.body(), response.statusCode()));
    }

    private String describeBytes(byte[] body, int status) {
        try {
            JsonNode node = mapper.readTree(body);
            if (node != null && node.hasNonNull("detail")) {
                return node.get("detail").asText();
            }
            if (node != null && node.hasNonNull("title")) {
                return node.get("title").asText();
            }
        } catch (IOException ignored) {
            // тело не JSON — отдаём общий текст
        }
        return "HTTP " + status;
    }

    private void expect(HttpResponse<String> response, int... allowed) {
        for (int code : allowed) {
            if (response.statusCode() == code) {
                return;
            }
        }
        throw error(response);
    }

    /** Собирает исключение из ProblemDetail; для 412 достаёт актуальное состояние записи. */
    private ApiException error(HttpResponse<String> response) {
        ContactDto current = null;
        String detail = "HTTP " + response.statusCode();
        try {
            JsonNode node = mapper.readTree(response.body());
            if (node != null) {
                if (node.hasNonNull("detail")) {
                    detail = node.get("detail").asText();
                } else if (node.hasNonNull("title")) {
                    detail = node.get("title").asText();
                }
                if (node.hasNonNull("current")) {
                    current = mapper.treeToValue(node.get("current"), ContactDto.class);
                }
            }
        } catch (IOException ignored) {
            // тело не JSON — оставляем код
        }
        return new ApiException(response.statusCode(), detail, current);
    }

    private List<ContactDto> readList(String body) {
        try {
            return mapper.readValue(body, new TypeReference<List<ContactDto>>() {
            });
        } catch (IOException error) {
            throw new ApiException("Не удалось разобрать ответ сервера: " + error.getMessage(), error);
        }
    }

    private <T> T read(String body, Class<T> type) {
        try {
            return mapper.readValue(body, type);
        } catch (IOException error) {
            throw new ApiException("Не удалось разобрать ответ сервера: " + error.getMessage(), error);
        }
    }

    private String payload(ContactDto dto) {
        return write(wire(dto));
    }

    private Wire wire(ContactDto dto) {
        return new Wire(dto.typeForWire(), dto.name(), dto.phone(), dto.email(),
                dto.organization(), dto.position(), dto.internalNumber());
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (IOException error) {
            throw new ApiException("Не удалось собрать запрос: " + error.getMessage(), error);
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private record Wire(String type, String name, String phone, String email,
                        String organization, String position, String internalNumber) {
    }

    private record CountResponse(int count) {
    }

    private record Revision(long revision) {
    }

    /**
     * Подписка на SSE с автопереподключением.
     *
     * <p>Держит {@code Last-Event-ID}, поэтому после обрыва догоняет пропущенное из журнала сервера.
     * Закрытие подписки закрывает поток и прерывает рабочий поток — иначе демон приложения
     * не дал бы JVM завершиться.
     */
    private final class SseSubscription implements EventSubscription {

        private final long startId;
        private final Consumer<ContactEventDto> onEvent;
        private final Runnable onOpen;
        private final Consumer<Throwable> onError;
        private final Thread worker;
        private volatile boolean closed;
        private volatile Stream<String> stream;

        SseSubscription(long startId, Consumer<ContactEventDto> onEvent, Runnable onOpen,
                        Consumer<Throwable> onError) {
            this.startId = startId;
            this.onEvent = onEvent;
            this.onOpen = onOpen;
            this.onError = onError;
            this.worker = new Thread(this::loop, "sse-events");
            this.worker.setDaemon(true);
        }

        void start() {
            worker.start();
        }

        @Override
        public void close() {
            closed = true;
            Stream<String> current = stream;
            if (current != null) {
                try {
                    current.close();
                } catch (RuntimeException ignored) {
                    // поток уже закрыт
                }
            }
            worker.interrupt();
        }

        private void loop() {
            long lastId = startId;
            long backoff = 1000;
            while (!closed) {
                try {
                    HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/api/events"))
                            .header("Accept", EVENT_STREAM)
                            .header("Last-Event-ID", Long.toString(lastId))
                            .GET()
                            .build();
                    HttpResponse<Stream<String>> response = http.send(request,
                            HttpResponse.BodyHandlers.ofLines());
                    if (response.statusCode() != 200) {
                        throw new ApiException(response.statusCode(),
                                "Поток событий: HTTP " + response.statusCode());
                    }
                    backoff = 1000;
                    onOpen.run();
                    stream = response.body();
                    try {
                        lastId = consume(stream, lastId);
                    } finally {
                        stream = null;
                        try {
                            response.body().close();
                        } catch (RuntimeException ignored) {
                            // соединение уже закрыто
                        }
                    }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (IOException error) {
                    if (!closed) {
                        onError.accept(new ApiException("Поток событий недоступен: " + error.getMessage(), error));
                    }
                } catch (RuntimeException error) {
                    if (!closed) {
                        onError.accept(error);
                    }
                }
                if (closed) {
                    return;
                }
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return;
                }
                backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
            }
        }

        private long consume(Stream<String> lines, long lastId) {
            long current = lastId;
            StringBuilder data = new StringBuilder();
            Iterator<String> iterator = lines.iterator();
            while (!closed && iterator.hasNext()) {
                String line = iterator.next();
                if (line.isEmpty()) {
                    current = dispatch(data, current);
                    data.setLength(0);
                    continue;
                }
                if (line.startsWith(":")) {
                    continue;
                }
                int colon = line.indexOf(':');
                String field = colon < 0 ? line : line.substring(0, colon);
                String value = colon < 0 ? "" : line.substring(colon + 1).trim();
                if ("data".equals(field)) {
                    if (data.length() > 0) {
                        data.append('\n');
                    }
                    data.append(value);
                }
            }
            return current;
        }

        private long dispatch(StringBuilder data, long current) {
            if (data.length() == 0) {
                return current;
            }
            try {
                ContactEventDto event = mapper.readValue(data.toString(), ContactEventDto.class);
                onEvent.accept(event);
                return Math.max(current, event.id());
            } catch (IOException error) {
                throw new ApiException("Не удалось разобрать событие: " + error.getMessage(), error);
            }
        }
    }
}
