package org.example.client;

/**
 * Событие журнала изменений, как оно приходит по SSE и из {@code GET /api/events/history}.
 *
 * @param id       ревизия
 * @param at       ISO-8601 момент изменения
 * @param kind     {@code CREATED}/{@code UPDATED}/{@code DELETED}/…
 * @param name     имя затронутого контакта ({@code null} для массовых операций)
 * @param before   состояние до операции
 * @param after    состояние после операции
 * @param affected сколько записей затронуто
 */
public record ContactEventDto(long id, String at, String kind, String name,
                              ContactDto before, ContactDto after, int affected) {

    /** Короткая строка для панели истории. */
    public String details() {
        if (affected > 1) {
            return "затронуто записей: " + affected;
        }
        if (before != null && after != null) {
            return before.phone() + " → " + after.phone();
        }
        if (after != null) {
            return after.phone();
        }
        if (before != null) {
            return before.phone();
        }
        return "";
    }

    /** Время в виде {@code ЧЧ:ММ:СС} для таблицы. */
    public String time() {
        if (at == null) {
            return "";
        }
        int start = at.indexOf('T');
        return start >= 0 && at.length() >= start + 9 ? at.substring(start + 1, start + 9) : at;
    }
}
