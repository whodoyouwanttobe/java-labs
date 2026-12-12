package org.example.server;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.example.model.Contact;
import org.example.model.CorporateContact;

/**
 * То, что уходит клиенту. Поля {@code position} и {@code internalNumber} есть только у корпоративного
 * контакта, остальные не сериализуются в {@code null}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ContactView(String type, String name, String phone, String email, String organization,
                          String position, String internalNumber, String updatedAt, String note) {

    public static ContactView of(Contact contact) {
        CorporateContact corporate = contact instanceof CorporateContact found ? found : null;
        return new ContactView(
                contact.getType(),
                contact.getName(),
                contact.getPhone(),
                contact.getEmail(),
                contact.getOrganization(),
                corporate == null ? null : corporate.getPosition(),
                corporate == null ? null : corporate.getInternalNumber(),
                contact.getUpdatedAt(),
                contact.getNote());
    }
}
