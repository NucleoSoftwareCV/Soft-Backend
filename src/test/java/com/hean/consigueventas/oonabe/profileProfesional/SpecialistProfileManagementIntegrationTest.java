package com.hean.consigueventas.oonabe.profileProfesional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hean.consigueventas.oonabe.common.enums.ApprovalStatus;
import com.hean.consigueventas.oonabe.common.enums.PublicationStatus;
import com.hean.consigueventas.oonabe.profileProfesional.entity.SpecialistProfile;
import com.hean.consigueventas.oonabe.profileProfesional.repository.SpecialistProfileRepository;
import com.hean.consigueventas.oonabe.user.entity.User;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Crear, editar, aprobar y publicar el perfil profesional. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SpecialistProfileManagementIntegrationTest {

    private static final String URL = "/api/v1/specialist-profiles";
    private static final String ANA = "specialist_ana";
    private static final String CARLOS = "specialist_carlos";
    private static final String NOT_A_WEB_ADDRESS = "javascript:alert(1)";
    private static final String COMPLETE = """
            {"publicName":"%s","profileCategory":"centro","biography":"Bio","description":"Descripción",
             "whatsappPhone":"+51987654321","phoneNumber":"987654321"}""";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private EntityManager em;
    @Autowired private UserRepository users;
    @Autowired private SpecialistProfileRepository profiles;

    private SpecialistProfile ana;

    @BeforeEach
    void completeProfileOfAna() {
        ana = profileOf(ANA);
        ana.setPhotoUrl("/foto.png");
        ana.setBannerUrl("/banner.png");
        ana.setBiography("Bio");
        ana.setDescription("Descripción");
        ana.setWhatsappPhone("+51987654321");
        ana.setApprovalStatus(ApprovalStatus.APROBADO);
        ana.setPublicationStatus(PublicationStatus.PUBLICADO);
        em.flush();
    }

    @Test
    void linksMustBeWebAddresses() throws Exception {
        for (String link : new String[]{NOT_A_WEB_ADDRESS, "data:text/html,hola", " JavaScript:alert(1)", "java\\tscript:alert(1)"}) {
            as(ANA, HttpMethod.PUT, URL + "/me/social-links",
                    "{\"platform\":\"INSTAGRAM\",\"profileUrl\":\"" + link + "\"}").andExpect(status().isBadRequest());
            as(ANA, HttpMethod.PATCH, URL + "/me", "{\"website\":\"" + link + "\"}").andExpect(status().isBadRequest());
        }
        as(ANA, HttpMethod.PUT, URL + "/me", COMPLETE.formatted("Ana").replace("{", "{\"website\":\"" + NOT_A_WEB_ADDRESS + "\","))
                .andExpect(status().isBadRequest());
        as(ANA, HttpMethod.PATCH, URL + "/me", "{\"website\":\"http://example.test/ana\"}")
                .andExpect(jsonPath("$.website").value("http://example.test/ana"));
        as(ANA, HttpMethod.PATCH, URL + "/me", "{\"website\":\"www.example.test\"}")
                .andExpect(jsonPath("$.website").value("https://www.example.test"));
    }

    // --- Crear y editar -----------------------------------------------------------------------

    @Test
    void aNewProfileStartsAsDraftWithItsOwnAddress() throws Exception {
        newAccount("pro_uno");
        newAccount("pro_dos");
        as("pro_uno", HttpMethod.POST, URL, COMPLETE.formatted("Centro Ñandú Sánchez"))
                .andExpect(status().is2xxSuccessful())
                .andExpect(jsonPath("$.slug").value("centro-nandu-sanchez"))
                .andExpect(jsonPath("$.profileCategory").value("CENTRO"))
                .andExpect(jsonPath("$.publicationStatus").value("BORRADOR"));
        as("pro_dos", HttpMethod.POST, URL, COMPLETE.formatted("Centro Ñandú Sánchez"))
                .andExpect(jsonPath("$.slug").value("centro-nandu-sanchez-2"));

        mvc.perform(get(URL + "/slug/centro-nandu-sanchez")).andExpect(status().isNotFound());
    }

    @Test
    void theFullUpdateReplacesTheDataAndTheAddress() throws Exception {
        as(ANA, HttpMethod.PUT, URL + "/me", COMPLETE.formatted("Ana Renovada"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicName").value("Ana Renovada"))
                .andExpect(jsonPath("$.slug").value("ana-renovada"));
        as(ANA, HttpMethod.PUT, URL + "/me", "{\"publicName\":\"Solo nombre\"}").andExpect(status().isBadRequest());
    }

    @Test
    void thePartialUpdateOnlyChangesWhatWasSent() throws Exception {
        String slug = ana.getSlug();
        as(ANA, HttpMethod.PATCH, URL + "/me", """
                {"biography":"  Nueva bio  ","publicEmail":"ana@example.test","website":"https://example.test","showGallery":false}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.biography").value("Nueva bio"))
                .andExpect(jsonPath("$.description").value("Descripción"))
                .andExpect(jsonPath("$.website").value("https://example.test"))
                .andExpect(jsonPath("$.slug").value(slug));
        as(ANA, HttpMethod.PATCH, URL + "/me", "{\"website\":\"\"}").andExpect(jsonPath("$.website").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"publicName\":\"   \"}",
            "{\"profileCategory\":\"OTRA\"}",
            "{\"whatsappPhone\":\"987654321\"}",
            "{\"whatsappPhone\":\"\"}",
            "{\"phoneNumber\":\"12\"}",
            "{\"publicEmail\":\"sin-arroba\"}"
    })
    void invalidDataIsRejected(String body) throws Exception {
        as(ANA, HttpMethod.PATCH, URL + "/me", body).andExpect(status().isBadRequest());
    }

    @Test
    void topicsAndTechniquesMustExist() throws Exception {
        long technique = createdId("/api/v1/techniques", "Técnica QA");
        long topic = createdId("/api/v1/work-topics", "Tema QA");
        as(ANA, HttpMethod.PATCH, URL + "/me", "{\"techniqueIds\":[%d],\"workTopicIds\":[%d]}".formatted(technique, topic))
                .andExpect(status().isOk());
        em.flush();
        em.clear();
        as(ANA, HttpMethod.GET, URL + "/me", "")
                .andExpect(jsonPath("$.techniques", hasItem("Técnica QA")))
                .andExpect(jsonPath("$.workTopics", hasItem("Tema QA")));
        as(ANA, HttpMethod.PATCH, URL + "/me", "{\"techniqueIds\":[999999]}").andExpect(status().isNotFound());
    }

    // --- Aprobar y publicar -------------------------------------------------------------------

    @Test
    void onlyACompleteProfileIsPublished() throws Exception {
        ana.setBannerUrl(null);
        ana.setDescription(" ");
        ana.setPublicationStatus(PublicationStatus.BORRADOR);
        em.flush();
        as(ANA, HttpMethod.PATCH, URL + "/me/publish", "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("banner, descripción")));
        mvc.perform(get(URL + "/slug/" + ana.getSlug())).andExpect(status().isNotFound());

        ana.setBannerUrl("/banner.png");
        ana.setDescription("Descripción");
        em.flush();
        as(ANA, HttpMethod.PATCH, URL + "/me/publish", "").andExpect(status().isOk());
        mvc.perform(get(URL + "/slug/" + ana.getSlug())).andExpect(status().isOk());

        as(ANA, HttpMethod.PATCH, URL + "/me/unpublish", "").andExpect(status().isOk());
        mvc.perform(get(URL + "/slug/" + ana.getSlug())).andExpect(status().isNotFound());
    }

    @Test
    void aRejectedProfileIsHiddenUntilItIsApprovedAgain() throws Exception {
        String decision = URL + "/" + ana.getId();
        asAdmin(HttpMethod.PATCH, decision + "/reject?rejectionReason=", "").andExpect(status().isBadRequest());
        asAdmin(HttpMethod.PATCH, decision + "/reject?rejectionReason=Faltan datos", "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("RECHAZADO"));
        mvc.perform(get(URL + "/slug/" + ana.getSlug())).andExpect(status().isNotFound());
        as(ANA, HttpMethod.PATCH, URL + "/me/publish", "").andExpect(status().isBadRequest());

        asAdmin(HttpMethod.PATCH, decision + "/approve", "").andExpect(status().isOk());
        as(ANA, HttpMethod.PATCH, URL + "/me/publish", "").andExpect(status().isOk());
    }

    @Test
    void aProfessionalCannotApproveOrRejectProfiles() throws Exception {
        String decision = URL + "/" + ana.getId();
        as(ANA, HttpMethod.PATCH, decision + "/approve", "").andExpect(status().isForbidden());
        as(CARLOS, HttpMethod.PATCH, decision + "/reject?rejectionReason=No", "").andExpect(status().isForbidden());
        as(ANA, HttpMethod.GET, URL + "/admin", "").andExpect(status().isForbidden());
        assertThat(ana.getApprovalStatus()).isEqualTo(ApprovalStatus.APROBADO);
    }

    @Test
    void theAdminFiltersByStatusAndThePublicOnlySeesPublishedProfiles() throws Exception {
        ana.setPublicationStatus(PublicationStatus.BORRADOR);
        em.flush();
        String slugs = "$.content[*].slug";
        for (String filter : new String[]{"", "&approvalStatus=APROBADO", "&publicationStatus=BORRADOR",
                "&approvalStatus=APROBADO&publicationStatus=BORRADOR"}) {
            asAdmin(HttpMethod.GET, URL + "/admin?size=100" + filter, "").andExpect(jsonPath(slugs, hasItem(ana.getSlug())));
        }
        mvc.perform(get(URL).param("size", "100")).andExpect(jsonPath(slugs, not(hasItem(ana.getSlug()))));

        ana.setPublicationStatus(PublicationStatus.PUBLICADO);
        em.flush();
        mvc.perform(get(URL).param("size", "100")).andExpect(jsonPath(slugs, hasItem(ana.getSlug())));
    }

    // --- Redes e idiomas ----------------------------------------------------------------------

    @Test
    void eachSocialNetworkIsSavedOnceAndUnknownOnesAreRejected() throws Exception {
        String links = URL + "/me/social-links";
        as(ANA, HttpMethod.PUT, links, "{\"platform\":\"instagram\",\"profileUrl\":\"https://instagram.com/a\"}").andExpect(status().isOk());
        as(ANA, HttpMethod.PUT, links, "{\"platform\":\"INSTAGRAM\",\"profileUrl\":\"https://instagram.com/b\"}").andExpect(status().isOk());
        as(ANA, HttpMethod.PUT, links, "{\"platform\":\"OTRA\",\"profileUrl\":\"https://example.test\"}").andExpect(status().isBadRequest());
        em.flush();
        as(ANA, HttpMethod.GET, URL + "/me", "")
                .andExpect(jsonPath("$.socialLinks[?(@.platform=='INSTAGRAM')]", hasSize(1)))
                .andExpect(jsonPath("$.socialLinks[?(@.platform=='INSTAGRAM')].profileUrl", hasItem("https://instagram.com/b")))
                .andExpect(jsonPath("$.publicationStatus").value("BORRADOR"));

        as(ANA, HttpMethod.DELETE, links + "/instagram", "").andExpect(status().is2xxSuccessful());
        em.flush();
        as(ANA, HttpMethod.DELETE, links + "/instagram", "").andExpect(status().isNotFound());
    }

    @Test
    void aLanguageIsSavedOnceAndOnlyItsOwnerDeletesIt() throws Exception {
        String languages = URL + "/me/languages";
        long id = json.readTree(as(ANA, HttpMethod.POST, languages, "{\"languageName\":\"Quechua\"}")
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        as(ANA, HttpMethod.POST, languages, "{\"languageName\":\"quechua\"}").andExpect(jsonPath("$.id").value(id));

        as(CARLOS, HttpMethod.DELETE, languages + "/" + id, "").andExpect(status().isNotFound());
        as(ANA, HttpMethod.DELETE, languages + "/" + id, "").andExpect(status().is2xxSuccessful());
    }

    private SpecialistProfile profileOf(String username) {
        return profiles.findByUserId(users.findByUsername(username).orElseThrow().getId()).orElseThrow();
    }

    private void newAccount(String username) {
        User account = new User();
        account.setUsername(username);
        account.setEmail(username + "@example.test");
        users.saveAndFlush(account);
    }

    private long createdId(String url, String name) throws Exception {
        return json.readTree(asAdmin(HttpMethod.POST, url, "{\"name\":\"" + name + "\"}")
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private ResultActions as(String username, HttpMethod method, String url, String body) throws Exception {
        return mvc.perform(request(method, url).with(user(username).roles("PROFESSIONAL"))
                .contentType("application/json").content(body));
    }

    private ResultActions asAdmin(HttpMethod method, String url, String body) throws Exception {
        return mvc.perform(request(method, url).with(user("admin_main1").roles("ADMIN"))
                .contentType("application/json").content(body));
    }
}
