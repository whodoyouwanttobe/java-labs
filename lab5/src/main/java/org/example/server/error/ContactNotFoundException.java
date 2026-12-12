package org.example.server.error;

/** Запрошенного контакта нет — HTTP 404. */
public class ContactNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ContactNotFoundException(String name) {
        super("Контакт с именем \"" + name + "\" не найден");
    }
}
