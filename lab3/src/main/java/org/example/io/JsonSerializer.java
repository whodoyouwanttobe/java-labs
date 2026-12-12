package org.example.io;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.example.io.dto.ContactDto;
import org.example.io.dto.ContactFileDto;
import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.EmergencyContact;

import java.io.IOException;
import java.nio.file.Path;

public class JsonSerializer implements Serializer {

    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Override
    public String getFormat() {
        return "json";
    }

    @Override
    public void save(Contact[] contacts, Path file) throws IOException {
        ContactFileDto data = new ContactFileDto();
        data.schemaVersion = SCHEMA_VERSION;
        data.contacts = new ContactDto[contacts.length];
        for (int i = 0; i < contacts.length; i++) {
            data.contacts[i] = toDto(contacts[i]);
        }
        mapper.writeValue(file.toFile(), data);
    }

    @Override
    public Contact[] load(Path file) throws IOException, SerializationException {
        ContactFileDto data;
        try {
            data = mapper.readValue(file.toFile(), ContactFileDto.class);
        } catch (JsonProcessingException e) {
            throw new SerializationException("файл повреждён или это не файл справочника");
        }
        if (data.schemaVersion != SCHEMA_VERSION) {
            throw new SerializationException(
                    "Версия файла " + data.schemaVersion + " не поддерживается, нужна " + SCHEMA_VERSION);
        }
        if (data.contacts == null) {
            throw new SerializationException("в файле нет списка контактов");
        }
        Contact[] contacts = new Contact[data.contacts.length];
        for (int i = 0; i < contacts.length; i++) {
            contacts[i] = fromDto(data.contacts[i], i + 1);
        }
        return contacts;
    }

    private ContactDto toDto(Contact contact) {
        ContactDto dto = new ContactDto();
        dto.type = contact.getType();
        dto.name = contact.getName();
        dto.phone = contact.getPhone();
        dto.email = contact.getEmail();
        dto.organization = contact.getOrganization();
        if (contact instanceof CorporateContact) {
            CorporateContact corporate = (CorporateContact) contact;
            dto.position = corporate.getPosition();
            dto.internalNumber = corporate.getInternalNumber();
        }
        return dto;
    }

    private Contact fromDto(ContactDto dto, int number) throws SerializationException {
        if (dto.name == null || dto.name.isBlank()) {
            throw new SerializationException("запись " + number + ": нет имени");
        }
        if (dto.type == null) {
            throw new SerializationException("запись " + number + ": нет типа");
        }
        switch (dto.type) {
            case "Contact":
                return new Contact(dto.name, dto.phone, dto.email, dto.organization);
            case "Emergency":
                return new EmergencyContact(dto.name, dto.phone, dto.email, dto.organization);
            case "Corporate":
                if (!CorporateContact.isValidInternalNumber(dto.internalNumber)) {
                    throw new SerializationException("Запись " + number + ": во внутреннем номере не только цифры");
                }
                return new CorporateContact(dto.name, dto.phone, dto.email, dto.organization,
                        dto.position, dto.internalNumber);
            default:
                throw new SerializationException("Запись " + number + ": неизвестный тип " + dto.type);
        }
    }
}
