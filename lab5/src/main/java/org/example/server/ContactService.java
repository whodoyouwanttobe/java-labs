package org.example.server;

import org.example.model.Contact;
import org.example.store.ContactStore;
import org.example.store.TrieNodeView;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class ContactService {

    private final ContactStore store;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public ContactService(ContactStore store) {
        this.store = store;
    }

    public void addChangeListener(Runnable listener) {
        listeners.add(listener);
    }

    private void fireChanged() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    public void add(Contact contact) {
        store.add(contact);
        fireChanged();
    }

    public void update(String oldName, Contact contact) {
        store.update(oldName, contact);
        fireChanged();
    }

    public Contact remove(String name) {
        Contact removed = store.remove(name);
        fireChanged();
        return removed;
    }

    public void clear() {
        for (Contact contact : store.toArray()) {
            store.remove(contact.getName());
        }
        fireChanged();
    }

    public void replaceAll(Contact[] contacts) {
        clear();
        for (Contact contact : contacts) {
            store.add(contact);
        }
        fireChanged();
    }

    public Contact find(String name) {
        return store.find(name);
    }

    public Contact[] findByPrefix(String prefix, int limit) {
        return store.findByPrefix(prefix, limit);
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
}
