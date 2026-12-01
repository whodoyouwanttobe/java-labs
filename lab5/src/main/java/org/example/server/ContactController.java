package org.example.server;

import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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

    @GetMapping
    public List<Contact> all(@RequestParam(name = "prefix", defaultValue = "") String prefix,
                             @RequestParam(name = "limit", defaultValue = "1000") int limit) {
        return List.of(service.findByPrefix(prefix, limit));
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

    public record NewContact(String type, String name, String phone, String email,
                             String organization, String position, String internalNumber) {

        Contact toContact() {
            if ("corporate".equalsIgnoreCase(type)) {
                return new CorporateContact(name, phone, email, organization,
                        position == null ? "" : position,
                        internalNumber == null ? "" : internalNumber);
            }
            return new Contact(name, phone, email, organization);
        }
    }
}
