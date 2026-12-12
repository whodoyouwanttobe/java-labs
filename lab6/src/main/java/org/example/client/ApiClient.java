package org.example.client;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public interface ApiClient {

    List<ContactDto> findAll(String prefix, int limit) throws ApiException;

    Optional<ContactDto> findByKey(String name) throws ApiException;

    /** Запись вместе с её ETag — иначе оптимистичную блокировку не построить. */
    Optional<VersionedContact> findVersioned(String name) throws ApiException;

    ContactDto create(ContactDto dto) throws ApiException;

    /** Изменение без проверки версии: сервер перезапишет запись. */
    default ContactDto update(String name, ContactDto dto) throws ApiException {
        return update(name, dto, null);
    }

    /**
     * Изменение с {@code If-Match}. {@code etag} = {@code null} — без проверки, {@code "*"} —
     * осознанная перезапись; устаревший ETag даёт {@link ApiException} со статусом 412.
     */
    ContactDto update(String name, ContactDto dto, String etag) throws ApiException;

    default void delete(String name) throws ApiException {
        delete(name, null);
    }

    void delete(String name, String etag) throws ApiException;

    int replaceAll(List<ContactDto> contacts) throws ApiException;

    int generate(int count) throws ApiException;

    /**
     * Экспорт справочника файлом через сеть: сервер сам сериализует данные.
     *
     * @param format  {@code json} или {@code bin}
     * @param version версия схемы 1..3, {@code null} — текущая
     * @return байты файла, полученные от сервера
     */
    byte[] export(String format, Integer version) throws ApiException;

    /**
     * Импорт файла через сеть: тело запроса — файл целиком, разбор и миграции делает сервер.
     *
     * @param content байты файла
     * @param format  {@code json}/{@code bin} или {@code null} — определить на сервере
     * @return сколько записей загружено
     */
    int importFile(byte[] content, String format) throws ApiException;

    /** Текущая ревизия журнала: с неё начинается подписка, чтобы не переигрывать прошлое. */
    long revision() throws ApiException;

    /** События строго после ревизии {@code since}. */
    List<ContactEventDto> history(long since) throws ApiException;

    /**
     * Подписка на поток изменений (SSE). Возвращается сразу; события приходят в фоновом потоке.
     *
     * @param lastEventId ревизия, после которой догонять пропущенное
     * @param onEvent     обработчик события (вызывается в потоке подписки)
     * @param onOpen      вызывается при каждом (пере)подключении — повод перечитать снимок
     * @param onError     ошибки соединения; подписка продолжает переподключаться
     */
    EventSubscription subscribeEvents(long lastEventId, Consumer<ContactEventDto> onEvent,
                                      Runnable onOpen, Consumer<Throwable> onError) throws ApiException;

    record VersionedContact(ContactDto contact, String etag) {
    }
}
