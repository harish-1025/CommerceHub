package com.commercehub.product;

import com.jayway.jsonpath.JsonPath;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://issuer.example",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://issuer.example/keys",
        "spring.security.oauth2.resourceserver.jwt.audiences=product-service"
})
@AutoConfigureMockMvc
class CatalogTests {
    static final String SELLER = "/api/v1/seller/products";
    static final String PUBLIC = "/api/v1/products";
    static final String DETAILS = """
            {"name":"Field Guide","description":"Pocket edition","price":19.95,"currency":"USD"}
            """;

    @Container
    static final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
    }

    @Autowired MockMvc api;

    private RequestPostProcessor seller(String subject) {
        return jwt().jwt(token -> token.issuer("https://issuer.example").subject(subject))
                .authorities(new SimpleGrantedAuthority("SCOPE_catalog.write"));
    }

    private String createBody(String sku, String details) {
        return """
                {"sku":"%s","details":%s}
                """.formatted(sku, details);
    }

    private long create(String sku, String details) throws Exception {
        var result = api.perform(post(SELLER).with(seller("alice")).contentType(APPLICATION_JSON)
                        .content(createBody(sku, details)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn();
        Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        return id.longValue();
    }

    private RequestPostProcessor taxonomyEditor() {
        return jwt().jwt(token -> token.issuer("https://issuer.example").subject("editor"))
                .authorities(new SimpleGrantedAuthority("SCOPE_catalog.categories.write"));
    }

    @Test
    void browseFiltersBeforePagingAndNeverLeaksDrafts() throws Exception {
        String categories = "/api/v1/categories";
        String categoryBody = """
                {"slug":"books","name":"Books"}
                """;
        api.perform(post(categories).with(seller("alice")).contentType(APPLICATION_JSON).content(categoryBody))
                .andExpect(status().isForbidden());
        api.perform(post(categories).with(taxonomyEditor()).contentType(APPLICATION_JSON).content(categoryBody))
                .andExpect(status().isCreated());
        api.perform(post(categories).with(taxonomyEditor()).contentType(APPLICATION_JSON).content(categoryBody))
                .andExpect(status().isConflict());
        api.perform(get(categories)).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].slug").value("books"));
        String details = DETAILS.replace("\"currency\":\"USD\"", "\"currency\":\"USD\",\"category\":\"books\"")
                .replace("Field Guide", "Alpine Survey");
        long first = create("SURVEY-A", details);
        create("SURVEY-DRAFT", details);
        long last = create("SURVEY-B", details);
        long unrelated = create("SURVEY-OTHER", DETAILS.replace("Field Guide", "Alpine Survey"));
        for (long id : new long[]{first, last, unrelated}) {
            api.perform(put(SELLER + "/" + id + "/publication").with(seller("alice"))).andExpect(status().isOk());
        }
        api.perform(get(PUBLIC).param("name", "sUrVeY")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(3));
        api.perform(get(PUBLIC).param("category", "books").param("name", "ALpInE").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].sku").value("SURVEY-A"))
                .andExpect(jsonPath("$.totalItems").value(2)).andExpect(jsonPath("$.totalPages").value(2));
        api.perform(get(PUBLIC).param("category", "books").param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].sku").value("SURVEY-B"))
                .andExpect(jsonPath("$.items[0].category.slug").value("books"));
        api.perform(get(PUBLIC).param("name", "%")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(0));
        api.perform(get(PUBLIC).param("size", "101")).andExpect(status().isBadRequest());
        api.perform(get(categories).param("page", "-1")).andExpect(status().isBadRequest());
        api.perform(put(SELLER + "/" + first).with(seller("alice")).contentType(APPLICATION_JSON)
                        .content(details.replace("books", "missing")))
                .andExpect(status().isNotFound());
        api.perform(get(PUBLIC + "/" + first)).andExpect(jsonPath("$.category.slug").value("books"));
    }

    @Test
    void draftIsPrivateAndOnlyItsOwnerCanEditAndPublish() throws Exception {
        long id = create("GUIDE-LIFECYCLE", DETAILS);
        String item = SELLER + "/" + id;
        api.perform(get(PUBLIC + "/" + id)).andExpect(status().isNotFound());
        api.perform(get(item).with(seller("alice"))).andExpect(status().isOk());
        api.perform(get(item).with(seller("bob"))).andExpect(status().isNotFound());
        api.perform(put(item).with(seller("bob")).contentType(APPLICATION_JSON).content(DETAILS))
                .andExpect(status().isNotFound());
        api.perform(put(item + "/publication").with(seller("bob"))).andExpect(status().isNotFound());
        api.perform(put(item).with(seller("alice")).contentType(APPLICATION_JSON)
                        .content(DETAILS.replace("19.95", "25.50")))
                .andExpect(status().isOk());
        for (int attempt = 0; attempt < 2; attempt++) {
            api.perform(put(item + "/publication").with(seller("alice")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        }
        api.perform(get(PUBLIC + "/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(25.50))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.sellerSubject").doesNotExist());
    }

    @Test
    void enforcesWriteScopeSkuUniquenessAndCurrencyPrecision() throws Exception {
        String body = createBody("GUIDE-UNIQUE", DETAILS);
        api.perform(post(SELLER).contentType(APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        api.perform(post(SELLER).with(jwt()).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        create("GUIDE-UNIQUE", DETAILS);
        api.perform(post(SELLER).with(seller("bob")).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        for (String invalid : new String[]{DETAILS.replace("USD", "JPY"), DETAILS.replace("USD", "ZZZ"),
                DETAILS.replace("19.95", "0"), DETAILS.replace("Field Guide", "")}) {
            api.perform(post(SELLER).with(seller("alice")).contentType(APPLICATION_JSON)
                            .content(createBody("INVALID", invalid)))
                    .andExpect(status().isBadRequest());
        }
    }
}
