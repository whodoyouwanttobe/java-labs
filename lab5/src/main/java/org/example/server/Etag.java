package org.example.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.model.Contact;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Сильный ETag ресурса контакта: SHA-256 от канонического JSON представления.
 *
 * <p>Хеш считается по содержимому, а не по времени изменения, поэтому две одинаковые записи
 * получают одинаковый ETag, а любое изменение поля — новый. В заголовке значение всегда в кавычках,
 * как требует RFC 9110.
 */
public final class Etag {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Etag() {
    }

    public static String of(Contact contact) {
        try {
            byte[] canonical = MAPPER.writeValueAsBytes(ContactView.of(contact));
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical);
            return "\"" + HexFormat.of().formatHex(digest, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Не удалось вычислить ETag", error);
        }
    }

    /**
     * Сравнение с заголовком {@code If-Match}/{@code If-None-Match}: поддерживает список значений,
     * звёздочку и слабые валидаторы.
     */
    public static boolean matches(String header, String etag) {
        if (header == null || header.isBlank()) {
            return false;
        }
        for (String raw : header.split(",")) {
            String candidate = raw.trim();
            if (candidate.equals("*") || candidate.equals(etag)) {
                return true;
            }
            if (candidate.startsWith("W/") && candidate.substring(2).equals(etag)) {
                return true;
            }
        }
        return false;
    }

    /** ETag для набора данных, у которого нет собственного ресурса (снимок справочника). */
    public static String ofBytes(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            return "\"" + HexFormat.of().formatHex(digest, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("Не удалось вычислить ETag", error);
        }
    }

    public static String ofString(String content) {
        return ofBytes(content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8));
    }
}
