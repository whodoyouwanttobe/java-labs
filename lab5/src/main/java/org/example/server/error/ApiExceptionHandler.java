package org.example.server.error;

import jakarta.servlet.http.HttpServletRequest;
import org.example.io.SerializationError;
import org.example.io.SerializationException;
import org.example.server.ContactView;
import org.example.store.DuplicateKeyException;
import org.example.store.KeyNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;

/**
 * Единый формат ошибок — RFC 9457 (ProblemDetail).
 *
 * <pre>
 * 400 — некорректный запрос/JSON/параметр, битый или чужой файл
 * 404 — нет записи
 * 409 — дубликат ключа
 * 412 — устаревший If-Match: запись уже изменена другим клиентом
 * 422 — попытка изменить не-Editable, либо файл новее схемы (VERSION_TOO_NEW)
 * </pre>
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ContactNotFoundException.class)
    public ProblemDetail notFound(ContactNotFoundException error, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Контакт не найден", error.getMessage(), request);
    }

    @ExceptionHandler({KeyNotFoundException.class})
    public ProblemDetail keyNotFound(KeyNotFoundException error, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Контакт не найден", error.getMessage(), request);
    }

    @ExceptionHandler(NotEditableException.class)
    public ProblemDetail notEditable(NotEditableException error, HttpServletRequest request) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Контакт не редактируется",
                error.getMessage(), request);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail duplicate(DuplicateKeyException error, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "Контакт уже существует", error.getMessage(), request);
    }

    /**
     * 412: клиент прислал устаревший {@code If-Match}. В теле — актуальное состояние записи,
     * чтобы клиент мог показать конфликт и предложить осознанную перезапись.
     */
    @ExceptionHandler(PreconditionFailedException.class)
    public ProblemDetail preconditionFailed(PreconditionFailedException error, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.PRECONDITION_FAILED, "Контакт изменён",
                error.getMessage(), request);
        problem.setType(URI.create("urn:problem:precondition-failed"));
        if (error.getCurrent() != null) {
            problem.setProperty("current", ContactView.of(error.getCurrent()));
        }
        return problem;
    }

    @ExceptionHandler(SerializationException.class)
    public ProblemDetail serialization(SerializationException error, HttpServletRequest request) {
        if (error.code() == SerializationError.VERSION_TOO_NEW) {
            return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Файл новее схемы сервера",
                    error.getMessage(), request);
        }
        return problem(HttpStatus.BAD_REQUEST, "Файл не может быть прочитан",
                error.getMessage(), request);
    }

    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class, MissingServletRequestParameterException.class})
    public ProblemDetail badRequest(Exception error, HttpServletRequest request) {
        String detail = error.getMessage() == null ? "Некорректный запрос" : error.getMessage();
        return problem(HttpStatus.BAD_REQUEST, "Некорректный запрос", detail, request);
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail,
                                         HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }
}
