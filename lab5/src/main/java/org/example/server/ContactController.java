package org.example.server;

import org.example.model.Contact;
import org.example.model.Editable;
import org.example.server.error.ContactNotFoundException;
import org.example.server.error.NotEditableException;
import org.example.server.error.PreconditionFailedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * REST-ручки справочника.
 *
 * <p>Оптимистичная блокировка: чтение отдаёт {@code ETag} (хеш содержимого), а {@code PUT}/{@code DELETE}
 * принимают {@code If-Match}. Если запись успели изменить, возвращается 412 с актуальным состоянием —
 * клиент показывает конфликт и решает, перезаписывать ли.
 */
@RestController
@RequestMapping("/api/contacts")
public class ContactController {

    private final ContactService service;

    public ContactController(ContactService service) {
        this.service = service;
    }

    /** Выборка с фильтрами: {@code prefix}, {@code type}, {@code organization}, {@code limit}. */
    @GetMapping
    public List<ContactView> all(@RequestParam(name = "prefix", defaultValue = "") String prefix,
                                 @RequestParam(name = "type", required = false) String type,
                                 @RequestParam(name = "organization", required = false) String organization,
                                 @RequestParam(name = "limit", defaultValue = "1000") int limit) {
        return views(service.find(prefix, ContactKind.parse(type), organization, limit));
    }

    /** Под-ресурс варианта: автодополнение по префиксу имени. */
    @GetMapping("/search")
    public List<ContactView> search(@RequestParam(name = "prefix", defaultValue = "") String prefix,
                                    @RequestParam(name = "type", required = false) String type,
                                    @RequestParam(name = "organization", required = false) String organization,
                                    @RequestParam(name = "limit", defaultValue = "1000") int limit) {
        return views(service.find(prefix, ContactKind.parse(type), organization, limit));
    }

    /** Под-ресурс варианта: сколько контактов в поддереве префикса. */
    @GetMapping("/count")
    public CountResponse count(@RequestParam(name = "prefix", defaultValue = "") String prefix) {
        return new CountResponse(service.countByPrefix(prefix));
    }

    @GetMapping("/{name}")
    public ResponseEntity<ContactView> one(@PathVariable("name") String name,
                                           @RequestHeader(name = "If-None-Match", required = false)
                                           String ifNoneMatch) {
        Contact found = service.find(name);
        if (found == null) {
            throw new ContactNotFoundException(name);
        }
        String etag = Etag.of(found);
        if (Etag.matches(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
        }
        return ResponseEntity.ok().eTag(etag).body(ContactView.of(found));
    }

    @PostMapping
    public ResponseEntity<ContactView> create(@RequestBody NewContact body) {
        Contact contact = body.toContact();
        service.add(contact);
        URI location = UriComponentsBuilder.fromPath("/api/contacts/{name}")
                .buildAndExpand(contact.getName())
                .encode()
                .toUri();
        return ResponseEntity.created(location).eTag(Etag.of(contact)).body(ContactView.of(contact));
    }

    /** Изменять можно только {@link Editable}; иначе 422 — и по существующей записи, и по телу запроса. */
    @PutMapping("/{name}")
    public ResponseEntity<ContactView> update(@PathVariable("name") String name,
                                              @RequestHeader(name = "If-Match", required = false)
                                              String ifMatch,
                                              @RequestBody NewContact body) {
        Contact existing = service.find(name);
        if (existing == null) {
            throw new ContactNotFoundException(name);
        }
        requireFresh(name, existing, ifMatch);
        if (!(existing instanceof Editable)) {
            throw new NotEditableException(name, existing.getType());
        }
        Contact changed = body.toContact();
        if (!(changed instanceof Editable)) {
            throw new NotEditableException(name, changed.getType());
        }
        service.update(name, changed);
        Contact saved = service.find(changed.getName());
        return ResponseEntity.ok().eTag(Etag.of(saved)).body(ContactView.of(saved));
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<Void> delete(@PathVariable("name") String name,
                                       @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        Contact existing = service.find(name);
        if (existing == null) {
            throw new ContactNotFoundException(name);
        }
        requireFresh(name, existing, ifMatch);
        service.remove(name);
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

    /**
     * Проверка {@code If-Match}: пустой заголовок означает «клиент не претендует на версию» —
     * так работают старые клиенты и импорт, звёздочка — «перезаписать в любом случае».
     */
    private static void requireFresh(String name, Contact existing, String ifMatch) {
        if (ifMatch != null && !ifMatch.isBlank() && !Etag.matches(ifMatch, Etag.of(existing))) {
            throw new PreconditionFailedException(name, existing);
        }
    }

    private static List<ContactView> views(List<Contact> contacts) {
        return contacts.stream().map(ContactView::of).toList();
    }
}
