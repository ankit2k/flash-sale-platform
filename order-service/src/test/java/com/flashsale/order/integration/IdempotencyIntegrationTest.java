package com.flashsale.order.integration;

import com.flashsale.order.dto.request.OrderRequest;
import com.flashsale.order.dto.request.ProductRequest;
import com.flashsale.order.dto.response.ErrorResponse;
import com.flashsale.order.dto.response.OrderResponse;
import com.flashsale.order.dto.response.ProductResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IdempotencyIntegrationTest {

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>(DockerImageName.parse("mysql:8.0"))
            .withDatabaseName("flashsale").withUsername("flashsale").withPassword("flashsale");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"));

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    private String baseUrl() {
        return "http://localhost:" + port + "/api/v1";
    }

    private Long createProductWithStock(int stock) {
        LocalDateTime now = LocalDateTime.now();
        ProductRequest request = ProductRequest.builder()
                .name("Idempotency Test Widget").price(10_000L).stock(stock)
                .saleStartTime(now.minusMinutes(1)).saleEndTime(now.plusHours(1)).build();
        return restTemplate.postForEntity(baseUrl() + "/products", request, ProductResponse.class).getBody().getId();
    }

    @Test
    void sameIdempotencyKeyAndSamePayload_returnsIdenticalCachedResponse() {
        Long productId = createProductWithStock(10);
        OrderRequest orderRequest = OrderRequest.builder().userId(1L).productId(productId).quantity(1).build();
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "replay-key-1");
        HttpEntity<OrderRequest> entity = new HttpEntity<>(orderRequest, headers);

        ResponseEntity<OrderResponse> first = restTemplate.postForEntity(baseUrl() + "/orders", entity, OrderResponse.class);
        ResponseEntity<OrderResponse> second = restTemplate.postForEntity(baseUrl() + "/orders", entity, OrderResponse.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        // Same orderId proves this is a true replay, not a second order being created.
        assertThat(second.getBody().getOrderId()).isEqualTo(first.getBody().getOrderId());
    }

    @Test
    void sameIdempotencyKeyDifferentPayload_returnsConflict() {
        Long productId = createProductWithStock(10);
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "conflict-key-1");

        OrderRequest first = OrderRequest.builder().userId(2L).productId(productId).quantity(1).build();
        ResponseEntity<OrderResponse> firstResp = restTemplate.postForEntity(baseUrl() + "/orders", new HttpEntity<>(first, headers), OrderResponse.class);
        assertThat(firstResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // Same key, different quantity -> must be rejected, not silently accepted or replayed.
        OrderRequest differentPayload = OrderRequest.builder().userId(2L).productId(productId).quantity(2).build();
        ResponseEntity<ErrorResponse> secondResp = restTemplate.postForEntity(
                baseUrl() + "/orders", new HttpEntity<>(differentPayload, headers), ErrorResponse.class);

        assertThat(secondResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void missingIdempotencyKeyHeader_returnsBadRequest() {
        Long productId = createProductWithStock(10);
        OrderRequest orderRequest = OrderRequest.builder().userId(3L).productId(productId).quantity(1).build();

        ResponseEntity<ErrorResponse> response = restTemplate.postForEntity(baseUrl() + "/orders", orderRequest, ErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
