package org.example.server;

import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.EmergencyContact;

import java.util.Locale;

/** Тип контакта для фильтра {@code GET /api/contacts?type=...}. */
public enum ContactKind {

    CONTACT("contact"),
    CORPORATE("corporate"),
    EMERGENCY("emergency");

    private final String wireName;

    ContactKind(String wireName) {
        this.wireName = wireName;
    }

    /** @return {@code null}, если фильтр не задан */
    public static ContactKind parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        for (ContactKind kind : values()) {
            if (kind.wireName.equals(value)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Неизвестный тип контакта: " + raw
                + " (ожидается contact, corporate или emergency)");
    }

    public boolean matches(Contact contact) {
        return switch (this) {
            case CONTACT -> !(contact instanceof CorporateContact) && !(contact instanceof EmergencyContact);
            case CORPORATE -> contact instanceof CorporateContact;
            case EMERGENCY -> contact instanceof EmergencyContact;
        };
    }
}
