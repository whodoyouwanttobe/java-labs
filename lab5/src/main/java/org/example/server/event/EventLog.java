package org.example.server.event;

import org.example.model.Contact;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Кольцевой журнал изменений с монотонной ревизией.
 *
 * <p>Потокобезопасен: {@code append} и {@code since} синхронизированы, поэтому подписчик SSE
 * никогда не увидит событие с ревизией меньше уже прочитанной. Журнал ограничен по размеру:
 * при переполнении старые события вытесняются, а клиент при рассинхронизации просто перечитывает
 * полный снимок справочника.
 */
public final class EventLog {

    /** Сколько последних событий помним для догона после переподключения. */
    public static final int CAPACITY = 1000;

    private final Deque<ContactEvent> events = new ArrayDeque<>();
    private final Clock clock;
    private long revision;

    public EventLog() {
        this(Clock.systemUTC());
    }

    public EventLog(Clock clock) {
        this.clock = clock;
    }

    public synchronized ContactEvent append(ChangeKind kind, String name, Contact before, Contact after,
                                            int affected) {
        ContactEvent event = new ContactEvent(++revision, Instant.now(clock), kind, name, before, after,
                affected);
        events.addLast(event);
        while (events.size() > CAPACITY) {
            events.removeFirst();
        }
        return event;
    }

    /** События строго после ревизии {@code id}, в порядке возрастания. */
    public synchronized List<ContactEvent> since(long id) {
        List<ContactEvent> result = new ArrayList<>();
        for (ContactEvent event : events) {
            if (event.id() > id) {
                result.add(event);
            }
        }
        return result;
    }

    /** Текущая (последняя выданная) ревизия; 0 — изменений ещё не было. */
    public synchronized long currentRevision() {
        return revision;
    }

    /** Самая старая ревизия, которую ещё можно догнать. */
    public synchronized long oldestRevision() {
        ContactEvent first = events.peekFirst();
        return first == null ? revision + 1 : first.id();
    }

    public synchronized int size() {
        return events.size();
    }
}
