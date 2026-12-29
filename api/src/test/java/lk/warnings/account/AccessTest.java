package lk.warnings.account;

import lk.warnings.OracleTest;
import lk.warnings.Visitor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccessTest extends OracleTest {
    /** Adding an address here is a decision: it means anyone may use it without an account. */
    private static final Set<String> OPEN = Set.of("GET /api/v1/divisions", "GET /api/v1/reports", "GET /api/v1/reports/{report}/comments", "GET /api/v1/session", "POST /api/v1/session",
        "DELETE /api/v1/session", "POST /api/v1/account/code", "POST /api/v1/account", "POST /api/v1/password/code", "PUT /api/v1/password");

    @Autowired MockMvc mvc;
    @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;

    @Test void every_address_that_is_not_on_the_open_list_refuses_a_guest() throws Exception {
        Visitor guest = new Visitor(mvc);
        Set<String> seen = new TreeSet<>();
        for (var mapping : requestMappingHandlerMapping.getHandlerMethods().entrySet()) {
            if (!mapping.getValue().getBeanType().getName().startsWith("lk.warnings.")) continue;
            Set<RequestMethod> methods = mapping.getKey().getMethodsCondition().getMethods();
            assertTrue(!methods.isEmpty(), "Name the method of " + mapping);
            for (String path : mapping.getKey().getPatternValues()) for (RequestMethod method : methods) {
                seen.add(method + " " + path);
                if (OPEN.contains(method + " " + path)) continue;
                guest.send(request(HttpMethod.valueOf(method.name()), path.replaceAll("\\{[^}]+}", "1"))).andExpect(status().isUnauthorized());
            }
        }
        assertTrue(seen.containsAll(OPEN), "On the list but gone: " + OPEN);
        assertEquals(Set.of("POST /api/v1/me/delete", "GET /api/v1/me/reports", "POST /api/v1/me/reports",
            "DELETE /api/v1/me/reports/{id}", "GET /api/v1/me/votes", "PUT /api/v1/me/votes/{report}", "GET /api/v1/me/flags",
            "PUT /api/v1/me/flags/{report}", "GET /api/v1/me/standing", "GET /api/v1/me/follows", "PUT /api/v1/me/follows/{report}", "DELETE /api/v1/me/follows/{report}", "GET /api/v1/me/reports/{report}/comments", "POST /api/v1/me/reports/{report}/comments",
            "DELETE /api/v1/me/comments/{comment}", "PUT /api/v1/me/comment-flags/{comment}", "GET /api/v1/admin/comments", "DELETE /api/v1/admin/comments/{comment}", "GET /api/v1/admin/log", "GET /api/v1/admin/reports",
            "PUT /api/v1/admin/reports/{id}/hidden", "GET /api/v1/admin/blocked", "PUT /api/v1/admin/blocked/{account}", "DELETE /api/v1/admin/blocked/{account}"), minus(seen, OPEN), "Checked above; add new ones here");
    }

    private static Set<String> minus(Set<String> all, Set<String> some) {
        Set<String> left = new TreeSet<>(all);
        left.removeAll(some);
        return left;
    }
}
