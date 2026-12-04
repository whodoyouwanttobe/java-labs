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
