package org.example.server;

import org.example.generator.ContactGenerator;
import org.example.io.BinarySerializer;
import org.example.io.JsonSerializer;
import org.example.io.SerializationException;
import org.example.io.Serializer;
import org.example.model.Contact;
import org.example.server.event.ChangeKind;
import org.example.server.event.ContactEvent;
import org.example.server.event.EventLog;
import org.example.store.ContactStore;
import org.example.store.TrieNodeView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Единственная точка изменения справочника: контроллеры и GUI ходят только сюда,
 * поэтому подписчики видят все мутации.
 *
 * <p>Каждая мутация получает монотонную ревизию в {@link EventLog}: по ней клиент догоняет
 * пропущенные изменения после обрыва SSE-соединения.
 */
@Service
public class ContactService {

    private static final Logger log = LoggerFactory.getLogger(ContactService.class);

    static final int MAX_BATCH = 100_000;
    private static final String JSON = "json";
    private static final String BIN = "bin";

    private final ContactStore store;
    private final EventLog events = new EventLog();
    private final List<Consumer<ContactEvent>> listeners = new CopyOnWriteArrayList<>();

    public ContactService(ContactStore store) {
        this.store = store;
    }

    /** Подписка «что-то изменилось», без деталей — её использует GUI того же процесса. */
    public void addChangeListener(Runnable listener) {
        listeners.add(event -> listener.run());
    }

    /** Подписка с деталями изменения — её использует SSE-канал. */
    public void addEventListener(Consumer<ContactEvent> listener) {
        listeners.add(listener);
    }

    public EventLog eventLog() {
        return events;
    }

    /** Вызывается вне блокировки хранилища: слушатель может сам читать справочник. */
    private void fireChanged(ContactEvent event) {
        for (Consumer<ContactEvent> listener : listeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException error) {
                log.warn("Ошибка в слушателе изменений", error);
            }
        }
    }

    public void add(Contact contact) {
        store.add(contact);
        fireChanged(events.append(ChangeKind.CREATED, contact.getName(), null, contact, 1));
    }

    public void update(String oldName, Contact contact) {
        Contact before = store.find(oldName);
        store.update(oldName, contact);
        fireChanged(events.append(ChangeKind.UPDATED, contact.getName(), before, contact, 1));
    }

    public Contact remove(String name) {
        Contact removed = store.remove(name);
        if (removed != null) {
            fireChanged(events.append(ChangeKind.DELETED, name, removed, null, 1));
        }
        return removed;
    }

    public void clear() {
        int size = store.size();
        if (size == 0) {
            return;
        }
        store.clear();
        fireChanged(events.append(ChangeKind.CLEARED, null, null, null, size));
    }

    public void replaceAll(Contact[] contacts) {
        replaceAll(contacts, ChangeKind.REPLACED);
    }

    private void replaceAll(Contact[] contacts, ChangeKind kind) {
        if (contacts.length > MAX_BATCH) {
            throw new IllegalArgumentException("Слишком много контактов: " + contacts.length
                    + ", максимум " + MAX_BATCH);
        }
        store.replaceAll(contacts);
        fireChanged(events.append(kind, null, null, null, contacts.length));
    }

    public Contact find(String name) {
        return store.find(name);
    }

    public Contact[] findByPrefix(String prefix, int limit) {
        return store.findByPrefix(prefix, limit);
    }

    /**
     * Выборка с фильтрами: префикс имени (спуск по Trie), тип и организация (подстрока, без регистра).
     * {@code limit} обрезается снизу нулём: отрицательное значение означает «ничего не возвращать».
     */
    public List<Contact> find(String prefix, ContactKind kind, String organization, int limit) {
        int capped = Math.max(0, limit);
        if (capped == 0) {
            return List.of();
        }
        String needle = organization == null ? "" : organization.trim().toLowerCase(Locale.ROOT);
        boolean byKind = kind != null;
        boolean byOrganization = !needle.isEmpty();
        Contact[] candidates = byKind || byOrganization
                ? store.findByPrefix(prefix, Integer.MAX_VALUE)
                : store.findByPrefix(prefix, capped);
        List<Contact> result = new ArrayList<>(Math.min(capped, candidates.length));
        for (Contact contact : candidates) {
            if (byKind && !kind.matches(contact)) {
                continue;
            }
            if (byOrganization && !containsIgnoreCase(contact.getOrganization(), needle)) {
                continue;
            }
            result.add(contact);
            if (result.size() == capped) {
                break;
            }
        }
        return result;
    }

    private static boolean containsIgnoreCase(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    public int countByPrefix(String prefix) {
        return store.countByPrefix(prefix);
    }

    public Contact[] toArray() {
        return store.toArray();
    }

    public int size() {
        return store.size();
    }

    public int nodeCount() {
        return store.nodeCount();
    }

    public TrieNodeView snapshot(String prefix, int maxNodes) {
        return store.snapshot(prefix, maxNodes);
    }

    /** Генерация набора данных: одно событие на всю операцию, а не на каждый контакт. */
    public int generate(int count) {
        int target = Math.max(0, Math.min(count, MAX_BATCH));
        ContactGenerator generator = new ContactGenerator();
        for (int i = 0; i < target; i++) {
            store.add(generator.next(store));
        }
        if (target > 0) {
            fireChanged(events.append(ChangeKind.GENERATED, null, null, null, target));
        }
        return target;
    }

    /** Сериализация справочника в байты — для {@code POST /api/export}. */
    public ExportedFile export(String format, Integer version) throws IOException {
        Serializer serializer = serializer(format);
        int schemaVersion = version == null ? Serializer.SCHEMA_VERSION : version;
        if (schemaVersion < Serializer.MIN_SCHEMA_VERSION || schemaVersion > Serializer.SCHEMA_VERSION) {
            throw new IllegalArgumentException("Версия должна быть от " + Serializer.MIN_SCHEMA_VERSION
                    + " до " + Serializer.SCHEMA_VERSION);
        }
        Path temp = Files.createTempFile("contacts-export-", "." + serializer.getFormat());
        try {
            serializer.save(store.toArray(), temp, schemaVersion);
            return new ExportedFile(Files.readAllBytes(temp),
                    "contacts-v" + schemaVersion + "." + serializer.getFormat(),
                    serializer.getFormat());
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Чтение файла с миграцией и полной заменой справочника — для {@code POST /api/import}. */
    public int importFile(byte[] content, String format) throws IOException, SerializationException {
        Serializer serializer = format == null || format.isBlank() ? detect(content) : serializer(format);
        Path temp = Files.createTempFile("contacts-import-", "." + serializer.getFormat());
        try {
            Files.write(temp, content);
            Contact[] contacts = serializer.load(temp);
            replaceAll(contacts, ChangeKind.IMPORTED);
            return contacts.length;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Serializer serializer(String format) {
        String normalized = format == null ? "" : format.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case JSON -> new JsonSerializer();
            case BIN, "ctb" -> new BinarySerializer();
            default -> throw new IllegalArgumentException("Неизвестный формат: " + format
                    + " (ожидается json или bin)");
        };
    }

    /** Формат не указан — определяем по первому значимому байту: JSON начинается с '{'. */
    private static Serializer detect(byte[] content) {
        for (byte value : content) {
            if (value == ' ' || value == '\n' || value == '\r' || value == '\t') {
                continue;
            }
            return value == '{' ? new JsonSerializer() : new BinarySerializer();
        }
        throw new IllegalArgumentException("Пустое тело импорта");
    }

    public record ExportedFile(byte[] content, String fileName, String format) {
    }
}
