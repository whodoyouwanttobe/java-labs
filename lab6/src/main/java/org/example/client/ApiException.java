package org.example.client;

public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final transient ContactDto current;

    public ApiException(int status, String message) {
        this(status, message, null);
    }

    public ApiException(int status, String message, ContactDto current) {
        super(message);
        this.status = status;
        this.current = current;
    }

    public ApiException(String message, Throwable cause) {
        super(message, cause);
        this.status = 0;
        this.current = null;
    }

    public int getStatus() {
        return status;
    }

    /** Для 412: актуальное состояние записи на сервере, чтобы показать конфликт. */
    public ContactDto getCurrent() {
        return current;
    }

    public boolean isNetworkError() {
        return status == 0;
    }

    public boolean isConflict() {
        return status == 412;
    }
}
