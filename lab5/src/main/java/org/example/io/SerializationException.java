package org.example.io;

/** Ошибка чтения/записи файла справочника. */
public class SerializationException extends Exception {

    private static final long serialVersionUID = 1L;

    private final SerializationError code;

    public SerializationException(String message) {
        this(SerializationError.BAD_FORMAT, message);
    }

    public SerializationException(SerializationError code, String message) {
        super(message);
        this.code = code;
    }

    public SerializationError code() {
        return code;
    }
}
