package org.example.server;

/** Ответ массовых операций: сколько записей в справочнике после операции. */
public record CountResponse(int count) {
}
