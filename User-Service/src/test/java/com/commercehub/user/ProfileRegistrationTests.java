package com.commercehub.user;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProfileRegistrationTests extends UserApiIntegrationTest {
    @Test
    void concurrentRegistrationsReturnOneProfileAndProtectExistingData() throws Exception {
        String body = """
                {"fullName":"Reader","email":"parallel@example.com"}
                """;
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> register = () -> {
            ready.countDown();
            assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
            return api.perform(post(USERS).with(customer("parallel")).contentType(APPLICATION_JSON).content(body))
                    .andReturn().getResponse().getStatus();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(register);
            var second = pool.submit(register);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 200);
        }
        api.perform(post(USERS).with(customer("different")).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        api.perform(post(USERS).with(customer("parallel")).contentType(APPLICATION_JSON)
                        .content(body.replace("Reader", "Changed")))
                .andExpect(status().isConflict());
        api.perform(get(ME).with(customer("parallel"))).andExpect(jsonPath("$.fullName").value("Reader"));
        api.perform(delete(ME).with(customer("parallel"))).andExpect(status().isNoContent());
        api.perform(post(USERS).with(customer("parallel")).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }
}
