package org.example.server;

import org.example.generator.ContactGenerator;
import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.model.Editable;
import org.example.model.EmergencyContact;
import org.example.store.ContactStore;
import org.example.store.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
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
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/contacts")
public class ContactController {

    private static final int MAX_REPLACE = 100_000;
    private static final int MAX_GENERATE = 100_000;

    private final ContactService service;
    private final ContactStore store;

    public ContactController(ContactService service, ContactStore store) {
        this.service = service;
        this.store = store;
    }

    @GetMapping
    public List<Contact> all(@RequestParam(name = "prefix", defaultValue = "") String prefix,
                             @RequestParam(name = "limit", defaultValue = "1000") int limit) {
        return List.of(service.findByPrefix(prefix, Math.max(0, limit)));
    }

    @GetMapping("/{name}")
    public ResponseEntity<Contact> one(@PathVariable("name") String name) {
        Contact found = service.find(name);
        if (found == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(found);
    }

    @PostMapping
    public ResponseEntity<Contact> create(@RequestBody NewContact body) {
        Contact contact = body.toContact();
        service.add(contact);
        URI location = UriComponentsBuilder.fromPath("/api/contacts/{name}")
                .buildAndExpand(contact.getName())
                .encode()
                .toUri();
        return ResponseEntity.created(location).body(contact);
    }

    @PutMapping("/{name}")
    public ResponseEntity<Contact> update(@PathVariable("name") String name,
                                          @RequestBody NewContact body) {
        Contact existing = service.find(name);
        if (existing == null) {
            return ResponseEntity.notFound().build();
        }
        if (!(existing instanceof Editable)) {
            throw new NotEditableException(name, existing.getType());
        }
        Contact changed = body.toContact();
        service.update(name, changed);
        return ResponseEntity.ok(changed);
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<Void> delete(@PathVariable("name") String name) {
        Contact removed = service.remove(name);
        if (removed == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.noContent().build();
    }

    @PutMapping
    public CountResponse replaceAll(@RequestBody List<NewContact> body) {
        if (body.size() > MAX_REPLACE) {
            throw new IllegalArgumentException("Слишком много контактов в запросе: " + body.size()
                    + ", максимум " + MAX_REPLACE);
        }
        List<Contact> contacts = new ArrayList<>(body.size());
        for (NewContact item : body) {
            contacts.add(item.toContact());
        }
        service.replaceAll(contacts.toArray(new Contact[0]));
        return new CountResponse(service.size());
    }

    @PostMapping("/generate")
    public CountResponse generate(@RequestParam(name = "count", defaultValue = "100") int count) {
        int target = Math.max(0, Math.min(count, MAX_GENERATE));
        ContactGenerator generator = new ContactGenerator();
        int added = 0;
        while (added < target) {
            service.add(generator.next(store));
            added++;
        }
        return new CountResponse(added);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ProblemDetail> duplicate(DuplicateKeyException error) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Контакт уже существует");
        problem.setDetail(error.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(NotEditableException.class)
    public ResponseEntity<ProblemDetail> notEditable(NotEditableException error) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.UNPROCESSABLE_ENTITY);
        problem.setTitle("Контакт не редактируется");
        problem.setDetail(error.getMessage());
        return ResponseEntity.unprocessableEntity().body(problem);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> badRequest(IllegalArgumentException error) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Некорректный запрос");
        problem.setDetail(error.getMessage());
        return ResponseEntity.badRequest().body(problem);
    }

    public record CountResponse(int count) {
    }

    public static class NotEditableException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public NotEditableException(String name, String type) {
            super("Контакт '" + name + "' типа " + type + " нельзя изменить");
        }
    }

    public record NewContact(String type, String name, String phone, String email,
                             String organization, String position, String internalNumber) {

        Contact toContact() {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Поле name обязательно");
            }
            String kind = type == null ? "contact" : type.toLowerCase();
            return switch (kind) {
                case "corporate" -> new CorporateContact(name, nz(phone), nz(email), nz(organization),
                        nz(position), nz(internalNumber));
                case "emergency" -> new EmergencyContact(name, nz(phone), nz(email), nz(organization));
                default -> new Contact(name, nz(phone), nz(email), nz(organization));
            };
        }

        private static String nz(String value) {
            return value == null ? "" : value;
        }
    }
}
