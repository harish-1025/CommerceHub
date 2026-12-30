package com.commercehub.user;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProfileResourcesTests extends UserApiIntegrationTest {
    private static final String ADDRESSES = ME + "/addresses";
    private static final String SELLER = ME + "/seller-profile";
    private static final String ADDRESS = """
            {"line1":"12 Market St","city":"Pune","countryCode":"IN"}
            """;
    private static final String STORE = """
            {"displayName":"Market Books","description":"Independent bookstore"}
            """;

    @Test
    void addressBookScopesEveryOperationToTheOwner() throws Exception {
        register("address-owner");
        register("other-buyer");
        var owner = customer("address-owner");
        var other = customer("other-buyer");
        api.perform(get(ADDRESSES)).andExpect(status().isUnauthorized());
        api.perform(post(ADDRESSES).with(owner).contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        String location = api.perform(post(ADDRESSES).with(owner).contentType(APPLICATION_JSON).content(ADDRESS))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        api.perform(get(location).with(owner)).andExpect(jsonPath("$.city").value("Pune"));
        api.perform(get(ADDRESSES).with(owner)).andExpect(jsonPath("$.length()").value(1));
        api.perform(get(ADDRESSES).with(other)).andExpect(jsonPath("$.length()").value(0));
        api.perform(get(location).with(other)).andExpect(status().isNotFound());
        api.perform(put(location).with(other).contentType(APPLICATION_JSON).content(ADDRESS))
                .andExpect(status().isNotFound());
        api.perform(delete(location).with(other)).andExpect(status().isNotFound());
        api.perform(put(location).with(owner).contentType(APPLICATION_JSON).content(ADDRESS.replace("Pune", "Delhi")))
                .andExpect(status().isOk());
        api.perform(get(location).with(owner)).andExpect(jsonPath("$.city").value("Delhi"));
        api.perform(delete(location).with(owner)).andExpect(status().isNoContent());
        api.perform(get(location).with(owner)).andExpect(status().isNotFound());
    }

    private RequestPostProcessor seller(String subject) {
        return jwt().jwt(token -> token.issuer("https://identity.example").subject(subject))
                .authorities(new SimpleGrantedAuthority("SCOPE_seller.profile"));
    }

    @Test
    void sellerProfileRequiresPermissionAndBelongsToOneRegisteredUser() throws Exception {
        register("bookseller");
        register("second-seller");
        var owner = seller("bookseller");
        api.perform(post(SELLER).with(customer("bookseller")).contentType(APPLICATION_JSON).content(STORE))
                .andExpect(status().isForbidden());
        api.perform(post(SELLER).with(owner).contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        api.perform(post(SELLER).with(owner).contentType(APPLICATION_JSON).content(STORE))
                .andExpect(status().isCreated());
        api.perform(post(SELLER).with(owner).contentType(APPLICATION_JSON).content(STORE))
                .andExpect(status().isConflict());
        api.perform(get(SELLER).with(seller("second-seller"))).andExpect(status().isNotFound());
        api.perform(put(SELLER).with(owner).contentType(APPLICATION_JSON).content(STORE.replace("Market", "City")))
                .andExpect(status().isOk());
        api.perform(get(SELLER).with(owner)).andExpect(jsonPath("$.displayName").value("City Books"));
        api.perform(delete(SELLER).with(owner)).andExpect(status().isNoContent());
        api.perform(get(SELLER).with(owner)).andExpect(status().isNotFound());
    }
}
