package org.example.server;

import org.example.model.Contact;
import org.example.model.Editable;
import org.example.server.error.ContactNotFoundException;
import org.example.server.error.NotEditableException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/contacts")
public class ContactController {

    private final ContactService service;

    public ContactController(ContactService service) {
        this.service = service;
    }

    /** Выборка с фильтрами: {@code prefix}, {@code type}, {@code limit}. */
    @GetMapping
    public List<ContactView> all(@RequestParam(name = "prefix", defaultValue = "") String prefix,
                                 @RequestParam(name = "type", required = false) String type,
                                 @RequestParam(name = "limit", defaultValue = "1000") int limit) {
        return views(service.find(prefix, ContactKind.parse(type), limit));
    }

    /** Под-ресурс варианта: автодополнение по префиксу имени. */
    @GetMapping("/search")
    public List<ContactView> search(@RequestParam(name = "prefix", defaultValue = "") String prefix,
                                    @RequestParam(name = "type", required = false) String type,
                                    @RequestParam(name = "limit", defaultValue = "1000") int limit) {
        return views(service.find(prefix, ContactKind.parse(type), limit));
    }

    @GetMapping("/{name}")
    public ContactView one(@PathVariable("name") String name) {
        Contact found = service.find(name);
        if (found == null) {
            throw new ContactNotFoundException(name);
        }
        return ContactView.of(found);
    }

    @PostMapping
    public ResponseEntity<ContactView> create(@RequestBody NewContact body) {
        Contact contact = body.toContact();
        service.add(contact);
        URI location = UriComponentsBuilder.fromPath("/api/contacts/{name}")
                .buildAndExpand(contact.getName())
                .encode()
                .toUri();
        return ResponseEntity.created(location).body(ContactView.of(contact));
    }

    /** Изменять можно только {@link Editable}; иначе 422 — и по существующей записи, и по телу запроса. */
    @PutMapping("/{name}")
    public ContactView update(@PathVariable("name") String name, @RequestBody NewContact body) {
        Contact existing = service.find(name);
        if (existing == null) {
            throw new ContactNotFoundException(name);
        }
        if (!(existing instanceof Editable)) {
            throw new NotEditableException(name, existing.getType());
        }
        Contact changed = body.toContact();
        if (!(changed instanceof Editable)) {
            throw new NotEditableException(name, changed.getType());
        }
        service.update(name, changed);
        return ContactView.of(changed);
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<Void> delete(@PathVariable("name") String name) {
        if (service.remove(name) == null) {
            throw new ContactNotFoundException(name);
        }
        return ResponseEntity.noContent().build();
    }

    /** Массовая замена справочника — используется клиентом при импорте и синхронизации. */
    @PutMapping
    public CountResponse replaceAll(@RequestBody List<NewContact> body) {
        Contact[] contacts = body.stream().map(NewContact::toContact).toArray(Contact[]::new);
        service.replaceAll(contacts);
        return new CountResponse(service.size());
    }

    @PostMapping("/generate")
    public CountResponse generate(@RequestParam(name = "count", defaultValue = "100") int count) {
        return new CountResponse(service.generate(count));
    }

    private static List<ContactView> views(List<Contact> contacts) {
        return contacts.stream().map(ContactView::of).toList();
    }
}
