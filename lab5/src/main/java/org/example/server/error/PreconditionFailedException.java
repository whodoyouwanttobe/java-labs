package org.example.server.error;

import org.example.model.Contact;

/** 412: клиент прислал {@code If-Match} с устаревшей версией контакта. */
public class PreconditionFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient Contact current;

    public PreconditionFailedException(String name, Contact current) {
        super("Контакт '" + name + "' уже изменён другим клиентом");
        this.current = current;
    }

    /** Актуальное состояние записи, чтобы клиент мог показать конфликт и перезаписать осознанно. */
    public Contact getCurrent() {
        return current;
    }
}
