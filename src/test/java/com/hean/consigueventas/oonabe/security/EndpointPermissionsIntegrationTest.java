package com.hean.consigueventas.oonabe.security;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.PreAuthorizeAuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Recorre todas las rutas de la API y compara quién puede entrar con {@code permisos-rutas.txt}.
 * Si agregas una ruta, esta prueba falla hasta que la anotes ahí con el acceso que le corresponde:
 * PUBLICO, SESION (cualquier cuenta; el servicio comprueba el resto) o los roles permitidos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class EndpointPermissionsIntegrationTest {

    private static final List<String> ROLES = List.of("USER", "PROFESSIONAL", "ADMIN");
    private static final Authentication ANONYMOUS = new AnonymousAuthenticationToken(
            "prueba", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

    @Autowired private MockMvc mvc;
    @Autowired private ApplicationContext context;
    @Autowired private WebInvocationPrivilegeEvaluator urlRules;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;

    private final PreAuthorizeAuthorizationManager methodRules = new PreAuthorizeAuthorizationManager();

    private record Route(HttpMethod method, String path, HandlerMethod handler) {
        String key() {
            return method + " " + path;
        }

        String url() {
            return path.replaceAll("\\{[^}]+}", "1");
        }
    }

    @Test
    void everyRouteHasTheAccessWrittenInTheList() throws Exception {
        Map<String, String> actual = new TreeMap<>();
        routes().forEach(route -> actual.put(route.key(), accessOf(route)));

        assertThat(asText(actual)).isEqualTo(asText(expectedAccess()));
    }

    @Test
    void withoutASessionOnlyPublicRoutesAnswer() throws Exception {
        Map<String, String> expected = expectedAccess();
        List<String> wrong = new ArrayList<>();
        for (Route route : routes()) {
            int status = statusOf(json(route));
            boolean isPublic = "PUBLICO".equals(expected.get(route.key()));
            if (isPublic == (status == 401 || status == 403)) {
                wrong.add(route.key() + " -> " + status);
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    void aRoleThatIsNotInTheListNeverGetsAnAnswer() throws Exception {
        Map<String, String> expected = expectedAccess();
        List<String> wrong = new ArrayList<>();
        for (Route route : routes()) {
            String access = expected.get(route.key());
            if ("PUBLICO".equals(access) || "SESION".equals(access)) {
                continue;
            }
            for (String role : ROLES) {
                if (!Arrays.asList(access.split("\\+")).contains(role)) {
                    int status = statusOf(json(route).with(authentication(as(role))));
                    // 400: faltan datos obligatorios, que se leen antes de comprobar el rol.
                    if (status != 403 && status != 400 && status != 415) {
                        wrong.add(role + " " + route.key() + " -> " + status);
                    }
                }
            }
        }
        assertThat(wrong).isEmpty();
    }

    /** Si el controlador llega a ejecutarse y falla, la ruta respondió: se cuenta como 500. */
    private int statusOf(MockHttpServletRequestBuilder call) throws Exception {
        try {
            return mvc.perform(call).andReturn().getResponse().getStatus();
        } catch (ServletException failure) {
            return 500;
        }
    }

    private String accessOf(Route route) {
        if (allows(route, ANONYMOUS)) {
            return "PUBLICO";
        }
        List<String> allowed = ROLES.stream().filter(role -> allows(route, as(role))).toList();
        return allowed.size() == ROLES.size() ? "SESION" : String.join("+", allowed);
    }

    private boolean allows(Route route, Authentication who) {
        if (!urlRules.isAllowed("", route.url(), route.method().name(), who)) {
            return false;
        }
        Object controller = context.getBean(route.handler().getBeanType());
        var call = new SimpleMethodInvocation(controller,
                AopUtils.getMostSpecificMethod(route.handler().getMethod(), route.handler().getBeanType()));
        var decision = methodRules.check(() -> who, call);
        return decision == null || decision.isGranted();
    }

    private List<Route> routes() {
        List<Route> found = new ArrayList<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (handler.getBeanType().getPackageName().startsWith("com.hean")) {
                info.getMethodsCondition().getMethods().forEach(method -> info.getPatternValues().forEach(path ->
                        found.add(new Route(method.asHttpMethod(), path, handler))));
            }
        });
        assertThat(found).hasSizeGreaterThan(100);
        return found;
    }

    private static MockHttpServletRequestBuilder json(Route route) {
        return request(route.method(), route.url()).contentType("application/json");
    }

    private static Authentication as(String role) {
        return UsernamePasswordAuthenticationToken.authenticated(
                "prueba", null, AuthorityUtils.createAuthorityList("ROLE_" + role));
    }

    private static Map<String, String> expectedAccess() throws Exception {
        String list = new ClassPathResource("permisos-rutas.txt").getContentAsString(StandardCharsets.UTF_8);
        return new TreeMap<>(list.lines().filter(line -> !line.isBlank() && !line.startsWith("#"))
                .map(line -> line.trim().split("\\s+"))
                .collect(Collectors.toMap(parts -> parts[1] + " " + parts[2], parts -> parts[0])));
    }

    private static String asText(Map<String, String> access) {
        return access.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining("\n"));
    }
}
