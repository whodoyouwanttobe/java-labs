package org.example.server.error;

/** Попытка изменить контакт, который не реализует {@code Editable} — HTTP 422. */
public class NotEditableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public NotEditableException(String name, String type) {
        super("Контакт \"" + name + "\" типа " + type + " нельзя изменить: тип только для чтения");
    }
}
