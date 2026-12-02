package org.example.client;

import java.util.List;
import java.util.Optional;

public interface ApiClient {

    List<ContactDto> findAll(String prefix, int limit) throws ApiException;

    Optional<ContactDto> findByKey(String name) throws ApiException;

    ContactDto create(ContactDto dto) throws ApiException;

    ContactDto update(String name, ContactDto dto) throws ApiException;

    void delete(String name) throws ApiException;

    int replaceAll(List<ContactDto> contacts) throws ApiException;

    int generate(int count) throws ApiException;
}
