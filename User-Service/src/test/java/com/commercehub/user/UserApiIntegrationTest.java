package com.commercehub.user;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://identity.example",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://identity.example/keys",
        "spring.security.oauth2.resourceserver.jwt.audiences=user-service"
})
@AutoConfigureMockMvc
abstract class UserApiIntegrationTest {
    protected static final String USERS = "/api/v1/users";
    protected static final String ME = USERS + "/me";
    static final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17");

    static {
        database.start();
    }

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
    }

    @Autowired MockMvc api;

    protected RequestPostProcessor customer(String subject) {
        return jwt().jwt(token -> token.issuer("https://identity.example").subject(subject));
    }

    protected void register(String subject) throws Exception {
        String payload = """
                {"fullName":"Test User","email":"%s@example.com"}
                """.formatted(subject);
        api.perform(post(USERS)
                        .with(customer(subject)).contentType(APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated());
    }
}
