package com.flashsale.order.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashsale.order.dto.request.OrderRequest;
import com.flashsale.order.dto.request.PaymentRequest;
import com.flashsale.order.dto.response.OrderResponse;
import com.flashsale.order.dto.response.PaymentResponse;
import com.flashsale.order.dto.request.ProductRequest;
import com.flashsale.order.dto.response.ProductResponse;
import com.flashsale.order.enums.OrderStatus;
import com.flashsale.order.enums.PaymentMethod;
import com.flashsale.order.enums.PaymentStatus;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderIntegrationTest {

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

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private String baseUrl() {
        return "http://localhost:" + port + "/api/v1";
    }

    @Test
    void fullHappyPath_createOrderInitiatePaymentAndConfirmViaSimulatedGatewayEvent() throws Exception {
        // 1. Create a product with an active sale window.
        LocalDateTime now = LocalDateTime.now();
        ProductRequest productRequest = ProductRequest.builder()
                .name("Integration Test Widget")
                .price(50_000L)
                .stock(5)
                .saleStartTime(now.minusMinutes(1))
                .saleEndTime(now.plusHours(1))
                .build();
        ResponseEntity<ProductResponse> productResp = restTemplate.postForEntity(baseUrl() + "/products", productRequest, ProductResponse.class);
        assertThat(productResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Long productId = productResp.getBody().getId();

        // 2. Create an order for that product.
        OrderRequest orderRequest = OrderRequest.builder().userId(555L).productId(productId).quantity(1).build();
        HttpHeaders headers = new HttpHeaders();
        headers.set("Idempotency-Key", "order-key-integration-1");
        ResponseEntity<OrderResponse> orderResp = restTemplate.postForEntity(
                baseUrl() + "/orders", new HttpEntity<>(orderRequest, headers), OrderResponse.class);
        assertThat(orderResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String orderId = orderResp.getBody().getOrderId();
        assertThat(orderResp.getBody().getStatus()).isEqualTo(OrderStatus.PENDING);

        // 3. Initiate payment for that order.
        PaymentRequest paymentRequest = PaymentRequest.builder()
                .orderId(orderId).amount(50_000L).paymentMethod(PaymentMethod.UPI).build();
        HttpHeaders payHeaders = new HttpHeaders();
        payHeaders.set("Idempotency-Key", "payment-key-integration-1");
        ResponseEntity<PaymentResponse> paymentResp = restTemplate.postForEntity(
                baseUrl() + "/payments", new HttpEntity<>(paymentRequest, payHeaders), PaymentResponse.class);
        assertThat(paymentResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        String paymentId = paymentResp.getBody().getPaymentId();

        // 4. Order should transition to PAYMENT_PENDING once the outbox publisher fires.
        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            ResponseEntity<OrderResponse> check = restTemplate.getForEntity(baseUrl() + "/orders/" + orderId, OrderResponse.class);
            assertThat(check.getBody().getStatus()).isEqualTo(OrderStatus.PAYMENT_PENDING);
        });

        // 5. Simulate what payment-processor-service would publish on success.
        String resultEventJson = String.format("""
                {"eventId":"evt-1","orderId":"%s","paymentId":"%s","status":"SUCCESS",
                 "gatewayReference":"GW-TEST123","reason":null,"processedAt":"%s"}
                """, orderId, paymentId, LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        kafkaTemplate.send("payment.success", orderId, resultEventJson);

        // 6. Order should converge to CONFIRMED.
        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            ResponseEntity<OrderResponse> check = restTemplate.getForEntity(baseUrl() + "/orders/" + orderId, OrderResponse.class);
            assertThat(check.getBody().getStatus()).isEqualTo(OrderStatus.CONFIRMED);

            ResponseEntity<PaymentResponse> payCheck = restTemplate.getForEntity(baseUrl() + "/payments/" + paymentId, PaymentResponse.class);
            assertThat(payCheck.getBody().getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        });
    }
}
