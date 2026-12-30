package com.commercehub.user;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UserServiceApplicationTests extends UserApiIntegrationTest {
    private static final String PHONE = "+123456789012345";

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
        api.perform(get(USERS).param("email", "alice@example.com").with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_users.admin"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        api.perform(delete(ME).with(alice)).andExpect(status().isNoContent());
        api.perform(get(ME).with(alice)).andExpect(status().isNotFound());
    }
}
