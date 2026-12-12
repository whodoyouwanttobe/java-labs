package org.example.client;

import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.EmergencyContact;

public record ContactDto(String type, String name, String phone, String email,
                         String organization, String position, String internalNumber,
                         String updatedAt, String note) {

    public static ContactDto from(Contact contact) {
        if (contact instanceof CorporateContact corporate) {
            return new ContactDto("Corporate", corporate.getName(), corporate.getPhone(),
                    corporate.getEmail(), corporate.getOrganization(),
                    corporate.getPosition(), corporate.getInternalNumber(),
                    corporate.getUpdatedAt(), corporate.getNote());
        }
        if (contact instanceof EmergencyContact) {
            return new ContactDto("Emergency", contact.getName(), contact.getPhone(),
                    contact.getEmail(), contact.getOrganization(), null, null,
                    contact.getUpdatedAt(), contact.getNote());
        }
        return new ContactDto("Contact", contact.getName(), contact.getPhone(),
                contact.getEmail(), contact.getOrganization(), null, null,
                contact.getUpdatedAt(), contact.getNote());
    }

    public Contact toContact() {
        if ("Corporate".equalsIgnoreCase(type)) {
            return new CorporateContact(name, phone, email, organization,
                    position == null ? "" : position,
                    internalNumber == null ? "" : internalNumber,
                    updatedAt, note);
        }
        if ("Emergency".equalsIgnoreCase(type)) {
            return new EmergencyContact(name, phone, email, organization, updatedAt, note);
        }
        return new Contact(name, phone, email, organization, updatedAt, note);
    }

    public String typeForWire() {
        return type == null ? "contact" : type.toLowerCase();
    }
}
