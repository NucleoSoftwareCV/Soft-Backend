package com.hean.consigueventas.oonabe.masterdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Técnicas, temas de trabajo y ciudades: el admin los gestiona y el público solo ve los activos. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CatalogAdminIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    @ParameterizedTest
    @ValueSource(strings = {"techniques", "work-topics"})
    void theAdminCreatesRenamesAndDeactivates(String catalog) throws Exception {
        String url = "/api/v1/" + catalog;
        long id = create(url, "{\"name\":\"  Prueba QA  \"}");
        mvc.perform(get(url + "/search").param("name", "prueba qa"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Prueba QA"));
        admin(HttpMethod.POST, url, "{\"name\":\"PRUEBA QA\"}").andExpect(status().isBadRequest());

        admin(HttpMethod.PUT, url + "/" + id, "{\"name\":\"Prueba QA 2\",\"active\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Prueba QA 2"));
        long second = create(url, "{\"name\":\"Prueba QA 3\"}");
        admin(HttpMethod.PUT, url + "/" + second, "{\"name\":\"prueba qa 2\",\"active\":true}")
                .andExpect(status().isBadRequest());

        admin(HttpMethod.PATCH, url + "/" + id + "/desactivar", "").andExpect(status().isOk());
        mvc.perform(get(url + "/active")).andExpect(jsonPath("$[*].name", not(hasItem("Prueba QA 2"))));
        mvc.perform(get(url + "/search").param("name", "Prueba QA 2")).andExpect(status().isNotFound());
        admin(HttpMethod.GET, url + "?active=false", "").andExpect(jsonPath("$[*].name", hasItem("Prueba QA 2")));
        admin(HttpMethod.GET, url, "").andExpect(jsonPath("$[*].name", hasItem("Prueba QA 3")));
    }

    @Test
    void theAdminManagesCities() throws Exception {
        String url = "/api/v1/cities";
        String city = "{\"name\":\"Ciudad QA\",\"province\":\"Lima\",\"countryCode\":\"PE\",\"active\":true}";
        long id = create(url, city);
        mvc.perform(get(url)).andExpect(jsonPath("$[*].name", hasItem("Ciudad QA")));
        admin(HttpMethod.POST, url, city).andExpect(status().isBadRequest());
        long second = create(url, city.replace("Ciudad QA", "Ciudad QA 2"));
        admin(HttpMethod.PUT, url + "/" + second, city).andExpect(status().isBadRequest());

        admin(HttpMethod.PUT, url + "/" + id, city.replace("true", "false")).andExpect(status().isOk());
        mvc.perform(get(url)).andExpect(jsonPath("$[*].name", not(hasItem("Ciudad QA"))));
        admin(HttpMethod.GET, url + "/admin?active=false", "").andExpect(jsonPath("$[*].name", hasItem("Ciudad QA")));

        admin(HttpMethod.DELETE, url + "/" + id, "").andExpect(status().isOk());
        admin(HttpMethod.GET, url + "/admin", "").andExpect(jsonPath("$[*].name", not(hasItem("Ciudad QA"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"techniques", "work-topics", "cities"})
    void somethingUnknownIsNotFoundAndAnEmptyNameIsInvalid(String catalog) throws Exception {
        String url = "/api/v1/" + catalog;
        admin(HttpMethod.PUT, url + "/999999", "{\"name\":\"Nada\",\"countryCode\":\"PE\"}").andExpect(status().isNotFound());
        admin(HttpMethod.POST, url, "{}").andExpect(status().isBadRequest());
        admin(HttpMethod.POST, url, "{\"name\":\"  \"}").andExpect(status().isBadRequest());
        if (catalog.equals("cities")) {
            admin(HttpMethod.DELETE, url + "/999999", "").andExpect(status().isNotFound());
        } else {
            admin(HttpMethod.PATCH, url + "/999999/desactivar", "").andExpect(status().isNotFound());
            mvc.perform(get(url + "/search").param("name", "no existe")).andExpect(status().isNotFound());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"techniques", "work-topics", "cities"})
    void onlyTheAdminWrites(String catalog) throws Exception {
        String url = "/api/v1/" + catalog;
        for (String role : new String[]{"USER", "PROFESSIONAL"}) {
            send(HttpMethod.POST, url, "{\"name\":\"Intruso\"}", role).andExpect(status().isForbidden());
            send(HttpMethod.PUT, url + "/1", "{\"name\":\"Intruso\"}", role).andExpect(status().isForbidden());
        }
        mvc.perform(request(HttpMethod.POST, url).contentType("application/json").content("{\"name\":\"Intruso\"}"))
                .andExpect(status().isUnauthorized());
    }

    private long create(String url, String body) throws Exception {
        return json.readTree(admin(HttpMethod.POST, url, body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private ResultActions admin(HttpMethod method, String url, String body) throws Exception {
        return send(method, url, body, "ADMIN");
    }

    private ResultActions send(HttpMethod method, String url, String body, String role) throws Exception {
        return mvc.perform(request(method, url).with(user("catalogo").roles(role))
                .contentType("application/json").content(body));
    }
}
