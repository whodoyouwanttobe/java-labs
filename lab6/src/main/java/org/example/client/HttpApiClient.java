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
import java.util.List;
import java.util.Optional;

public class HttpApiClient implements ApiClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final String JSON = "application/json";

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
    public ContactDto update(String name, ContactDto dto) {
        HttpRequest request = base(HttpRequest.newBuilder().uri(URI.create(baseUrl + "/api/contacts/" + encode(name))))
                .header("Content-Type", JSON)
                .PUT(HttpRequest.BodyPublishers.ofString(payload(dto), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request);
        expect(response, 200);
        return read(response.body(), ContactDto.class);
    }

    @Override
    public void delete(String name) {
        HttpRequest request = base(HttpRequest.newBuilder().uri(URI.create(baseUrl + "/api/contacts/" + encode(name))))
                .DELETE()
                .build();
        expect(send(request), 204, 200);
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

    private void expect(HttpResponse<String> response, int... allowed) {
        for (int code : allowed) {
            if (response.statusCode() == code) {
                return;
            }
        }
        throw new ApiException(response.statusCode(), describe(response));
    }

    private String describe(HttpResponse<String> response) {
        try {
            JsonNode node = mapper.readTree(response.body());
            if (node != null && node.hasNonNull("detail")) {
                return node.get("detail").asText();
            }
            if (node != null && node.hasNonNull("title")) {
                return node.get("title").asText();
            }
        } catch (Exception ignored) {
            // тело не JSON — покажем только код
        }
        return "HTTP " + response.statusCode();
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
}
