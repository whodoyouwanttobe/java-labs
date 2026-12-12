package org.example.csv;

import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.EmergencyContact;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class CsvLoader {

    private static final int BASE_FIELDS = 5;
    private static final int CORPORATE_FIELDS = 7;

    public List<CsvParseException> load(Path file, List<Contact> contacts) throws IOException {
        List<CsvParseException> errors = new ArrayList<>();

        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            reader.readLine();
            String line;
            int lineNumber = 1;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) {
                    continue;
                }
                try {
                    contacts.add(parseLine(line, lineNumber));
                } catch (CsvParseException e) {
                    errors.add(e);
                }
            }
        }
        return errors;
    }

    private Contact parseLine(String line, int lineNumber) throws CsvParseException {
        String[] parts = line.split(CsvSaver.SEPARATOR, -1);
        if (parts.length < BASE_FIELDS) {
            throw new CsvParseException("Недостаточно полей", lineNumber, CsvErrorCode.WRONG_FIELD_COUNT);
        }
        String type = parts[0].trim();
        String name = parts[1].trim();
        String phone = parts[2].trim();
        String email = parts[3].trim();
        String organization = parts[4].trim();
        if (name.isEmpty()) {
            throw new CsvParseException("Пустое имя контакта", lineNumber, CsvErrorCode.EMPTY_REQUIRED_FIELD);
        }

        switch (type.toLowerCase(Locale.ROOT)) {
            case "contact":
                return new Contact(name, phone, email, organization);
            case "emergency":
                return new EmergencyContact(name, phone, email, organization);
            case "corporate":
                if (parts.length < CORPORATE_FIELDS) {
                    throw new CsvParseException("Недостаточно полей для Corporate", lineNumber,
                            CsvErrorCode.WRONG_FIELD_COUNT);
                }
                String position = parts[5].trim();
                String internalNumber = parts[6].trim();
                if (!CorporateContact.isValidInternalNumber(internalNumber)) {
                    throw new CsvParseException("Внутренний номер содержит не цифры", lineNumber,
                            CsvErrorCode.BAD_NUMBER);
                }
                return new CorporateContact(name, phone, email, organization, position, internalNumber);
            default:
                throw new CsvParseException("Неизвестный тип " + type, lineNumber, CsvErrorCode.UNKNOWN_TYPE);
        }
    }
}

