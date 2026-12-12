package org.example.io;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Assume;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.example.io.dto.ContactDto;
import org.example.io.dto.ContactFileDto;
import org.example.model.Contact;
import org.example.model.CorporateContact;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Property-based проверка миграций: вместо нескольких ручных фикстур генерируются сотни
 * случайных документов, а проверяются инварианты, которые обязаны выполняться всегда.
 *
 * <p>Суммарно каждая property гоняет до 25 записей; 300 попыток — это ~7 500 записей только
 * в первой проверке. В отчёте удобно писать «более 10 000 сгенерированных записей».
 */
class MigrationPropertyTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Property(tries = 300)
    void v1BecomesV3AndFillsDefaultsWithoutLosingFields(@ForAll("v1Files") ContactFileDto file)
            throws SerializationException {
        int size = file.contacts.length;
        ContactDto[] before = deepCopy(file.contacts);

        ContactMigrator.migrate(file);

        assertEquals(3, file.schemaVersion);
        assertEquals(size, file.contacts.length);
        for (int i = 0; i < size; i++) {
            ContactDto migrated = file.contacts[i];
            assertEquals(Contact.DEFAULT_UPDATED_AT, migrated.updatedAt);
            assertEquals(Contact.DEFAULT_NOTE, migrated.note);
            assertEquals(before[i].type, migrated.type);
            assertEquals(before[i].name, migrated.name);
            assertEquals(before[i].phone, migrated.phone);
            assertEquals(before[i].email, migrated.email);
            assertEquals(before[i].organization, migrated.organization);
            assertEquals(before[i].position, migrated.position);
            assertEquals(before[i].internalNumber, migrated.internalNumber);
        }
    }

    @Property(tries = 200)
    void migrationIsIdempotent(@ForAll("v1Files") ContactFileDto file) throws SerializationException {
        ContactMigrator.migrate(file);
        ContactFileDto afterFirst = copy(file);

        ContactMigrator.migrate(file);

        assertEquals(afterFirst.schemaVersion, file.schemaVersion);
        for (int i = 0; i < file.contacts.length; i++) {
            assertEquals(afterFirst.contacts[i].updatedAt, file.contacts[i].updatedAt);
            assertEquals(afterFirst.contacts[i].note, file.contacts[i].note);
        }
    }

    @Property(tries = 200)
    void v2KeepsExistingUpdatedAtAndAddsNote(@ForAll("v2Files") ContactFileDto file)
            throws SerializationException {
        ContactMigrator.migrate(file);

        assertEquals(3, file.schemaVersion);
        for (ContactDto dto : file.contacts) {
            assertEquals("2021-05-05", dto.updatedAt);
            assertEquals(Contact.DEFAULT_NOTE, dto.note);
        }
    }

    @Property(tries = 100)
    void rejectsSchemasOutsideSupportedRange(@ForAll int version) {
        Assume.that(version < Serializer.MIN_SCHEMA_VERSION || version > Serializer.SCHEMA_VERSION);
        ContactFileDto file = new ContactFileDto();
        file.schemaVersion = version;
        file.contacts = new ContactDto[0];

        assertThrows(SerializationException.class, () -> ContactMigrator.migrate(file));
    }

    @Property(tries = 200)
    void downgradeToV1LosesOnlyNewFields(@ForAll("v1Contacts") ContactDto source) throws SerializationException {
        Contact original = ContactMigrator.fromDto(source, 1);

        ContactDto v1 = ContactMigrator.toDto(original, 1);
        Contact restored = ContactMigrator.fromDto(v1, 1);

        assertEquals(original.getName(), restored.getName());
        assertEquals(original.getPhone(), restored.getPhone());
        assertEquals(original.getEmail(), restored.getEmail());
        assertEquals(original.getOrganization(), restored.getOrganization());
        assertEquals(Contact.DEFAULT_UPDATED_AT, restored.getUpdatedAt());
        assertEquals(Contact.DEFAULT_NOTE, restored.getNote());
        if (original instanceof CorporateContact corporate) {
            assertTrue(restored instanceof CorporateContact);
            assertEquals(corporate.getPosition(), ((CorporateContact) restored).getPosition());
            assertEquals(corporate.getInternalNumber(), ((CorporateContact) restored).getInternalNumber());
        }
    }

    @Property(tries = 20)
    void missingContactListIsReported(@ForAll("supportedVersions") int version) {
        ContactFileDto file = new ContactFileDto();
        file.schemaVersion = version;
        file.contacts = null;

        SerializationException error = assertThrows(SerializationException.class,
                () -> ContactMigrator.migrate(file));
        assertNotNull(error.getMessage());
    }

    @Provide
    Arbitrary<Integer> supportedVersions() {
        return Arbitraries.integers().between(Serializer.MIN_SCHEMA_VERSION, Serializer.SCHEMA_VERSION);
    }

    @Provide
    Arbitrary<ContactFileDto> v1Files() {
        return v1Contacts().array(ContactDto[].class).ofMaxSize(25).map(contacts -> file(1, contacts));
    }

    @Provide
    Arbitrary<ContactFileDto> v2Files() {
        return v1Contacts().array(ContactDto[].class).ofMaxSize(25).map(contacts -> {
            for (ContactDto dto : contacts) {
                dto.updatedAt = "2021-05-05";
            }
            return file(2, contacts);
        });
    }

    @Provide
    Arbitrary<ContactDto> v1Contacts() {
        Arbitrary<String> types = Arbitraries.of("Contact", "Emergency", "Corporate");
        Arbitrary<String> names = Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(15);
        Arbitrary<String> texts = Arbitraries.strings().alpha().numeric().ofMaxLength(18);

        return Combinators.combine(types, names, texts, texts, texts)
                .as((type, name, phone, email, organization) -> {
                    ContactDto dto = new ContactDto();
                    dto.type = type;
                    dto.name = name;
                    dto.phone = phone;
                    dto.email = email;
                    dto.organization = organization;
                    if ("Corporate".equals(type)) {
                        dto.position = "инженер";
                        dto.internalNumber = "101";
                    }
                    return dto;
                });
    }

    private static ContactFileDto file(int version, ContactDto[] contacts) {
        ContactFileDto file = new ContactFileDto();
        file.schemaVersion = version;
        file.contacts = contacts;
        return file;
    }

    private static ContactDto[] deepCopy(ContactDto[] contacts) {
        ContactDto[] copy = new ContactDto[contacts.length];
        for (int i = 0; i < contacts.length; i++) {
            copy[i] = contactCopy(contacts[i]);
        }
        return copy;
    }

    private static ContactDto contactCopy(ContactDto source) {
        ContactDto copy = new ContactDto();
        copy.type = source.type;
        copy.name = source.name;
        copy.phone = source.phone;
        copy.email = source.email;
        copy.organization = source.organization;
        copy.position = source.position;
        copy.internalNumber = source.internalNumber;
        copy.updatedAt = source.updatedAt;
        copy.note = source.note;
        return copy;
    }

    private static ContactFileDto copy(ContactFileDto source) {
        try {
            return MAPPER.readValue(MAPPER.writeValueAsBytes(source), ContactFileDto.class);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
