package org.example.server.event;

/** Вид изменения справочника, попадающий в журнал событий. */
public enum ChangeKind {
    CREATED,
    UPDATED,
    DELETED,
    CLEARED,
    REPLACED,
    GENERATED,
    IMPORTED
}
