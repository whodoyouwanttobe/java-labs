package org.example.client;

/** Подписка на поток изменений; закрывается при выходе из приложения или переподключении. */
public interface EventSubscription extends AutoCloseable {

    @Override
    void close();
}
