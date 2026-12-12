package org.example.server;

import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.EmergencyContact;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/** Тело запроса {@code POST /api/contacts} и {@code PUT /api/contacts/{name}}. */
public record NewContact(String type, String name, String phone, String email, String organization,
                         String position, String internalNumber, String updatedAt, String note) {

    public Contact toContact() {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Поле name обязательно");
        }
        String kind = type == null || type.isBlank() ? "contact" : type.trim().toLowerCase(Locale.ROOT);
        String date = updatedAt == null || updatedAt.isBlank() ? LocalDate.now().toString() : updatedAt;
        String text = note == null ? "" : note;
        String key = name.trim();

        return switch (kind) {
            case "contact" -> new Contact(key, nz(phone), nz(email), nz(organization), date, text);
            case "emergency" -> new EmergencyContact(key, nz(phone), nz(email), nz(organization), date, text);
            case "corporate" -> {
                CorporateContact contact = new CorporateContact(key, nz(phone), nz(email), nz(organization),
                        nz(position), nz(internalNumber), date, text);
                List<String> errors = contact.validate();
                if (!errors.isEmpty()) {
                    throw new IllegalArgumentException(String.join("; ", errors));
                }
                yield contact;
            }
            default -> throw new IllegalArgumentException("Неизвестный тип контакта: " + type
                    + " (ожидается contact, corporate или emergency)");
        };
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }
}
