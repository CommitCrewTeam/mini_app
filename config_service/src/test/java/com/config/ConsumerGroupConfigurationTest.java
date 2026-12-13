package com.config;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.security.user.name=config-test",
        "spring.security.user.password=config-test-password"
})
class ConsumerGroupConfigurationTest {
    @Autowired
    TestRestTemplate rest;

    @Test
    void servesDistinctExistingGroupsFromCentralRepository() {
        assertGroup("inventory_service", "inventory-reserve-stock-v1");
        assertGroup("notification_service", "notification_service");
    }

    private void assertGroup(String application, String expected) {
        var response = rest.withBasicAuth("config-test", "config-test-password")
                .getForEntity("/" + application + "/default", JsonNode.class);
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isNotNull();
        boolean found = false;
        for (JsonNode source : response.getBody().path("propertySources")) {
            JsonNode group = source.path("source").get("spring.kafka.consumer.group-id");
            if (group != null) {
                assertThat(group.asText()).isEqualTo(expected);
                found = true;
                break;
            }
        }
        assertThat(found).as("central group for %s", application).isTrue();
    }
}
