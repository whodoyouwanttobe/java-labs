package org.example.server.event;

import org.example.model.Contact;

import java.time.Instant;

/**
 * Одно изменение справочника. {@code id} — сквозная ревизия: по ней клиент догоняет пропущенные
 * события после обрыва связи (заголовок {@code Last-Event-ID}).
 *
 * @param id       монотонно растущая ревизия
 * @param at       момент изменения
 * @param kind     вид операции
 * @param name     имя затронутого контакта ({@code null} для массовых операций)
 * @param before   состояние до операции ({@code null} при создании)
 * @param after    состояние после операции ({@code null} при удалении)
 * @param affected сколько записей затронуто (1 для одиночной операции)
 */
public record ContactEvent(long id, Instant at, ChangeKind kind, String name,
                           Contact before, Contact after, int affected) {
}
