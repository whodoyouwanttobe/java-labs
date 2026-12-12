package org.example.csv;

import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.Editable;
import org.example.model.EmergencyContact;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvLoaderTest {

    @TempDir
    Path dir;

    @Test
    void savedContactsAreLoadedBack() throws IOException {
        List<Contact> contacts = List.of(
                new Contact("Анна", "+7", "a@mail.ru", "НГТУ"),
                new CorporateContact("Борис", "+8", "b@mail.ru", "ООО \"Рога\"", "Инженер", "12")
        );
        Path file = dir.resolve("contacts.csv");
        new CsvSaver().save(file, contacts);

        List<Contact> loaded = new ArrayList<>();
        List<CsvParseException> errors = new CsvLoader().load(file, loaded);

        assertTrue(errors.isEmpty());
        assertEquals(contacts, loaded);
    }

    @Test
    void separatorInFieldIsNotSaved() {
        List<Contact> contacts = List.of(new Contact("Борис; мл.", "+8", "", ""));
        assertThrows(IOException.class, () -> new CsvSaver().save(dir.resolve("bad.csv"), contacts));
    }

    @Test
    void unknownTypeIsSkipped() throws IOException {
        Path file = write("Friend;Иван;+7;;НГТУ");
        List<CsvParseException> errors = new CsvLoader().load(file, new ArrayList<>());
        assertEquals(CsvErrorCode.UNKNOWN_TYPE, errors.get(0).getErrorCode());
    }

    @Test
    void lettersInInternalNumberAreError() throws IOException {
        Path file = write("Corporate;Иван;+7;;НГТУ;Инженер;12a");
        List<CsvParseException> errors = new CsvLoader().load(file, new ArrayList<>());
        assertEquals(CsvErrorCode.BAD_NUMBER, errors.get(0).getErrorCode());
    }

    @Test
    void brokenLineIsSkippedButValidLinesAreLoaded() throws IOException {
        Path file = write(
                "Contact;Анна;+7;;НГТУ",
                "Contact;Слишком;мало",
                "Contact;Борис;+8;;ООО");

        List<Contact> loaded = new ArrayList<>();
        List<CsvParseException> errors = new CsvLoader().load(file, loaded);

        assertEquals(2, loaded.size());
        assertEquals(1, errors.size());
        assertEquals(CsvErrorCode.WRONG_FIELD_COUNT, errors.get(0).getErrorCode());
        assertEquals(3, errors.get(0).getLineNumber());
    }

    @Test
    void emptyNameIsReported() throws IOException {
        Path file = write("Contact;;+7;;НГТУ");

        List<CsvParseException> errors = new CsvLoader().load(file, new ArrayList<>());

        assertEquals(1, errors.size());
        assertEquals(CsvErrorCode.EMPTY_REQUIRED_FIELD, errors.get(0).getErrorCode());
    }

    @Test
    void emergencyContactIsLoadedAsReadOnly() throws IOException {
        Path file = write("Emergency;Служба спасения;112;;");

        List<Contact> loaded = new ArrayList<>();
        List<CsvParseException> errors = new CsvLoader().load(file, loaded);

        assertTrue(errors.isEmpty());
        assertEquals(1, loaded.size());
        assertTrue(loaded.get(0) instanceof EmergencyContact);
        assertFalse(loaded.get(0) instanceof Editable, "EmergencyContact не должен быть Editable");
    }

    @Test
    void corporateFieldsAreParsed() throws IOException {
        Path file = write("Corporate;Иван;+7;i@mail.ru;НГТУ;Инженер;42");

        List<Contact> loaded = new ArrayList<>();
        new CsvLoader().load(file, loaded);

        CorporateContact corporate = (CorporateContact) loaded.get(0);
        assertEquals("Инженер", corporate.getPosition());
        assertEquals("42", corporate.getInternalNumber());
    }

    private Path write(String... lines) throws IOException {
        Path file = dir.resolve("test.csv");
        Files.writeString(file, CsvSaver.HEADER + "\n" + String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        return file;
    }
}

