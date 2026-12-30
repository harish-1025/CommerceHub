package com.commercehub.user;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://identity.example",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://identity.example/keys",
        "spring.security.oauth2.resourceserver.jwt.audiences=user-service"
})
@AutoConfigureMockMvc
class UserServiceApplicationTests {
    private static final String USERS = "/api/v1/users";
    private static final String ME = USERS + "/me";
    private static final String PHONE = "+123456789012345";
    @Container
    static final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
    }

    @Autowired MockMvc api;

    private RequestPostProcessor customer(String subject) {
        return jwt().jwt(token -> token.issuer("https://identity.example").subject(subject));
    }

    private String profile(String phone) {
        return """
                {"fullName":"Alice","email":"alice@example.com","phoneNumber":"%s"}
                """.formatted(phone);
    }

    @Test
    void ownProfileSurvivesRoundTripAndIsIsolatedFromOtherCustomers() throws Exception {
        var alice = customer("alice");
        var bob = customer("bob");
        api.perform(get(ME)).andExpect(status().isUnauthorized());
        api.perform(post(USERS).with(alice).contentType(APPLICATION_JSON).content(profile(PHONE)))
                .andExpect(status().isCreated());
        api.perform(get(ME).with(alice)).andExpect(jsonPath("$.phoneNumber").value(PHONE));
        api.perform(put(ME).with(alice).contentType(APPLICATION_JSON).content(profile("+987654321012345")))
                .andExpect(status().isOk());
        api.perform(get(ME).with(alice)).andExpect(jsonPath("$.phoneNumber").value("+987654321012345"));
        api.perform(get(ME).with(bob)).andExpect(status().isNotFound());
        api.perform(put(ME).with(bob).contentType(APPLICATION_JSON).content(profile(PHONE)))
                .andExpect(status().isNotFound());
        api.perform(delete(ME).with(bob)).andExpect(status().isNotFound());
        api.perform(get(USERS + "/1").with(bob)).andExpect(status().isForbidden());
        api.perform(get(USERS).with(alice)).andExpect(status().isForbidden());
        api.perform(patch(USERS + "/1/status").with(alice)).andExpect(status().isForbidden());
        api.perform(get(USERS).with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_users.admin"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        api.perform(delete(ME).with(alice)).andExpect(status().isNoContent());
        api.perform(get(ME).with(alice)).andExpect(status().isNotFound());
    }
}
