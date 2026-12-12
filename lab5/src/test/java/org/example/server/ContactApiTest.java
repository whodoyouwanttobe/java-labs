package org.example.server;

import org.example.model.Contact;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ContactApiTest {

    private static final String CORPORATE = """
            {"type":"corporate","name":"%s","phone":"+7900","email":"c@corp.local",
             "organization":"НГТУ","position":"инженер","internalNumber":"101"}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ContactService service;

    @BeforeEach
    void cleanStore() {
        service.clear();
    }

    @Test
    void listReturnsContacts() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(get("/api/contacts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Иван Иванов"))
                .andExpect(jsonPath("$[0].type").value("Corporate"))
                .andExpect(jsonPath("$[0].internalNumber").value("101"));
    }

    @Test
    void createReturnsCreatedAndLocation() throws Exception {
        mvc.perform(post("/api/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody("Пётр Петров")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(header().string("Location", containsString("/api/contacts/")))
                .andExpect(jsonPath("$.name").value("Пётр Петров"));

        assertEquals(1, service.size());
    }

    @Test
    void createWithoutNameReturnsBadRequest() throws Exception {
        mvc.perform(post("/api/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"contact\",\"phone\":\"+7900\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Некорректный запрос"));
    }

    @Test
    void duplicateNameReturnsConflictWithProblemDetail() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(post("/api/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody("Иван Иванов")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Контакт уже существует"))
                .andExpect(jsonPath("$.detail", containsString("Иван Иванов")));
    }

    @Test
    void putEditableContactReturnsUpdated() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(put("/api/contacts/Иван Иванов")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody("Иван Иванов").replace("101", "202")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.internalNumber").value("202"));
    }

    @Test
    void putNotEditableContactReturnsUnprocessable() throws Exception {
        mvc.perform(post("/api/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"emergency\",\"name\":\"Служба спасения\",\"phone\":\"112\"}"))
                .andExpect(status().isCreated());

        mvc.perform(put("/api/contacts/Служба спасения")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"emergency\",\"name\":\"Служба спасения\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Контакт не редактируется"));
    }

    @Test
    void putChangingTypeToNotEditableReturnsUnprocessable() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(put("/api/contacts/Иван Иванов")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"contact\",\"name\":\"Иван Иванов\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Контакт не редактируется"));
    }

    @Test
    void unknownContactReturnsNotFoundWithProblemDetail() throws Exception {
        mvc.perform(get("/api/contacts/Нет такого"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Контакт не найден"))
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void deleteRemovesContact() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(delete("/api/contacts/Иван Иванов"))
                .andExpect(status().isNoContent());

        mvc.perform(delete("/api/contacts/Иван Иванов"))
                .andExpect(status().isNotFound());
    }

    @Test
    void searchFiltersByPrefix() throws Exception {
        createCorporate("Иван Иванов");
        createCorporate("Пётр Петров");

        mvc.perform(get("/api/contacts/search").param("prefix", "Ив"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Иван Иванов"));
    }

    @Test
    void typeFilterSelectsOnlyCorporate() throws Exception {
        createCorporate("Иван Иванов");
        mvc.perform(post("/api/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"contact\",\"name\":\"Просто Контакт\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/contacts").param("type", "corporate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].type").value("Corporate"));
    }

    @Test
    void negativeLimitReturnsEmptyListNotError() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(get("/api/contacts").param("limit", "-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void exportJsonReturnsFileWithDisposition() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(post("/api/export").param("format", "json"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("contacts-v3.json")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(containsString("\"schema_version\" : 3")));
    }

    @Test
    void exportBinaryHonoursVersion() throws Exception {
        createCorporate("Иван Иванов");

        mvc.perform(post("/api/export").param("format", "bin").param("version", "2"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("contacts-v2.ctb")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_OCTET_STREAM));
    }

    @Test
    void importBrokenFileReturnsBadRequest() throws Exception {
        mvc.perform(post("/api/import")
                        .param("format", "json")
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content("{ это не json".getBytes()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Файл не может быть прочитан"));
    }

    @Test
    void importFileFromFutureVersionReturnsUnprocessable() throws Exception {
        mvc.perform(post("/api/import")
                        .param("format", "json")
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(fixture("future-version.json")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Файл новее схемы сервера"));
    }

    @Test
    void importOldFileMigratesToCurrentSchema() throws Exception {
        mvc.perform(post("/api/import")
                        .param("format", "json")
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(fixture("valid-v1.json")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(4));

        mvc.perform(get("/api/contacts").param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].updatedAt").value(Contact.DEFAULT_UPDATED_AT));
    }

    @Test
    void organizationFilterIsCaseInsensitive() throws Exception {
        createCorporate("Иван Иванов");
        mvc.perform(post("/api/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"contact\",\"name\":\"Пётр Петров\",\"organization\":\"ООО Альфа\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/contacts").param("organization", "нгту"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Иван Иванов"));
    }

    @Test
    void countReturnsSubtreeSize() throws Exception {
        createCorporate("Иван Иванов");
        createCorporate("Иван Петров");
        createCorporate("Пётр Петров");

        mvc.perform(get("/api/contacts/count").param("prefix", "Иван"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));
    }

    @Test
    void getReturnsEtagAndConditionalGetReturnsNotModified() throws Exception {
        createCorporate("Иван Иванов");

        String etag = mvc.perform(get("/api/contacts/Иван Иванов"))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andReturn().getResponse().getHeader("ETag");

        mvc.perform(get("/api/contacts/Иван Иванов").header("If-None-Match", etag))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", etag));
    }

    @Test
    void updateWithFreshIfMatchSucceeds() throws Exception {
        createCorporate("Иван Иванов");
        String etag = etagOf("Иван Иванов");

        mvc.perform(put("/api/contacts/Иван Иванов")
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody("Иван Иванов").replace("101", "202")))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(jsonPath("$.internalNumber").value("202"));
    }

    @Test
    void updateWithStaleIfMatchReturnsPreconditionFailedWithCurrent() throws Exception {
        createCorporate("Иван Иванов");
        String stale = etagOf("Иван Иванов");
        updateCorporate("Иван Иванов", "202");

        mvc.perform(put("/api/contacts/Иван Иванов")
                        .header("If-Match", stale)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody("Иван Иванов").replace("101", "999")))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.status").value(412))
                .andExpect(jsonPath("$.title").value("Контакт изменён"))
                .andExpect(jsonPath("$.type").value("urn:problem:precondition-failed"))
                .andExpect(jsonPath("$.current.internalNumber").value("202"));
    }

    @Test
    void wildcardIfMatchAllowsConsciousOverwrite() throws Exception {
        createCorporate("Иван Иванов");
        updateCorporate("Иван Иванов", "202");

        mvc.perform(put("/api/contacts/Иван Иванов")
                        .header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody("Иван Иванов").replace("101", "303")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.internalNumber").value("303"));
    }

    @Test
    void deleteWithStaleIfMatchReturnsPreconditionFailed() throws Exception {
        createCorporate("Иван Иванов");
        String stale = etagOf("Иван Иванов");
        updateCorporate("Иван Иванов", "202");

        mvc.perform(delete("/api/contacts/Иван Иванов").header("If-Match", stale))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.current.name").value("Иван Иванов"));
    }

    @Test
    void historyReplaysEventsSinceRevision() throws Exception {
        long before = service.eventLog().currentRevision();
        createCorporate("Иван Иванов");
        updateCorporate("Иван Иванов", "202");
        deleteContact("Иван Иванов");

        mvc.perform(get("/api/events/history").param("since", Long.toString(before)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].kind").value("CREATED"))
                .andExpect(jsonPath("$[0].name").value("Иван Иванов"))
                .andExpect(jsonPath("$[1].kind").value("UPDATED"))
                .andExpect(jsonPath("$[1].before.internalNumber").value("101"))
                .andExpect(jsonPath("$[2].kind").value("DELETED"))
                .andExpect(jsonPath("$[2].affected").value(1));
    }

    @Test
    void revisionEndpointTracksChanges() throws Exception {
        long before = service.eventLog().currentRevision();
        createCorporate("Иван Иванов");

        mvc.perform(get("/api/events/revision"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(before + 1));
    }

    private String etagOf(String name) throws Exception {
        return mvc.perform(get("/api/contacts/" + name))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
    }

    private void updateCorporate(String name, String internalNumber) throws Exception {
        mvc.perform(put("/api/contacts/" + name)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody(name).replace("101", internalNumber)))
                .andExpect(status().isOk());
    }

    private void deleteContact(String name) throws Exception {
        mvc.perform(delete("/api/contacts/" + name)).andExpect(status().isNoContent());
    }

    private void createCorporate(String name) throws Exception {
        mvc.perform(post("/api/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corporateBody(name)))
                .andExpect(status().isCreated());
    }

    private static String corporateBody(String name) {
        return CORPORATE.formatted(name);
    }

    private static byte[] fixture(String name) throws IOException, URISyntaxException {
        Path path = Path.of(ContactApiTest.class.getResource("/fixtures/" + name).toURI());
        return Files.readAllBytes(path);
    }
}
