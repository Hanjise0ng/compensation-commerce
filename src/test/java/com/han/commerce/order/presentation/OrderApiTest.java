package com.han.commerce.order.presentation;

import com.han.commerce.product.domain.Product;
import com.han.commerce.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OrderApiTest extends IntegrationTestSupport {

    @Value("${local.server.port}")
    private int port;

    private RestClient client() {
        return RestClient.create("http://localhost:" + port);
    }

    private Map<String, Object> orderBody(Long productId, int quantity) {
        return Map.of(
                "items", List.of(Map.of("productId", productId, "quantity", quantity)),
                "pointAmount", 0);
    }

    private Map rejectedOrder(Long memberId, Map<String, Object> body) {
        return client().post().uri("/api/orders")
                .header("X-Member-Id", String.valueOf(memberId))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((request, response) -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    return response.bodyTo(Map.class);
                });
    }

    @Test
    @DisplayName("인증 헤더가 없으면 401을 응답한다")
    void unauthenticated() {
        Product product = fixtures.product("키보드", 10_000, 10);

        HttpStatusCode status = client().post().uri("/api/orders")
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(orderBody(product.getId(), 1))
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("주문을 생성하고 주문번호로 조회한다")
    void placeAndGet() {
        Long memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);

        ResponseEntity<Map> created = client().post().uri("/api/orders")
                .header("X-Member-Id", String.valueOf(memberId))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(orderBody(product.getId(), 2))
                .retrieve()
                .toEntity(Map.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String orderNo = (String) created.getBody().get("orderNo");
        assertThat(((Number) created.getBody().get("payAmount")).longValue()).isEqualTo(20_000L);

        Map detail = client().get().uri("/api/orders/{orderNo}", orderNo)
                .header("X-Member-Id", String.valueOf(memberId))
                .retrieve()
                .body(Map.class);

        assertThat(detail.get("status")).isEqualTo("PENDING");
        assertThat((List<?>) detail.get("items")).hasSize(1);
    }

    @Test
    @DisplayName("다른 회원의 주문은 조회할 수 없다")
    void forbidden() {
        Long owner = fixtures.member();
        Long other = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);

        Map created = client().post().uri("/api/orders")
                .header("X-Member-Id", String.valueOf(owner))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(orderBody(product.getId(), 1))
                .retrieve()
                .body(Map.class);

        HttpStatusCode status = client().get().uri("/api/orders/{orderNo}", created.get("orderNo"))
                .header("X-Member-Id", String.valueOf(other))
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("결제 전 주문을 취소하면 200과 취소 상태를 응답하고, 조회해도 취소 상태다")
    void cancelBeforePayment() {
        Long memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        Map created = client().post().uri("/api/orders")
                .header("X-Member-Id", String.valueOf(memberId))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(orderBody(product.getId(), 1))
                .retrieve()
                .body(Map.class);

        ResponseEntity<Map> canceled = client().post().uri("/api/orders/{orderNo}/cancel", created.get("orderNo"))
                .header("X-Member-Id", String.valueOf(memberId))
                .retrieve()
                .toEntity(Map.class);

        assertThat(canceled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(canceled.getBody().get("status")).isEqualTo("CANCELED");
        Map detail = client().get().uri("/api/orders/{orderNo}", created.get("orderNo"))
                .header("X-Member-Id", String.valueOf(memberId))
                .retrieve()
                .body(Map.class);
        assertThat(detail.get("status")).isEqualTo("CANCELED");
    }

    @Test
    @DisplayName("다른 회원의 주문을 취소하려 하면 403을 응답한다")
    void cancelForbidden() {
        Long owner = fixtures.member();
        Long other = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        Map created = client().post().uri("/api/orders")
                .header("X-Member-Id", String.valueOf(owner))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(orderBody(product.getId(), 1))
                .retrieve()
                .body(Map.class);

        HttpStatusCode status = client().post().uri("/api/orders/{orderNo}/cancel", created.get("orderNo"))
                .header("X-Member-Id", String.valueOf(other))
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("결제를 마친 주문을 취소하면 202와 취소 요청 상태를 돌려준다")
    void cancelPaidOrder() {
        Long memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);
        Map created = client().post().uri("/api/orders")
                .header("X-Member-Id", String.valueOf(memberId))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(orderBody(product.getId(), 1))
                .retrieve()
                .body(Map.class);
        client().post().uri("/api/payments/confirm")
                .header("X-Member-Id", String.valueOf(memberId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("orderNo", created.get("orderNo"), "paymentKey", "pay-key-1",
                        "amount", created.get("payAmount")))
                .retrieve()
                .body(Map.class);

        ResponseEntity<Map> canceled = client().post().uri("/api/orders/{orderNo}/cancel", created.get("orderNo"))
                .header("X-Member-Id", String.valueOf(memberId))
                .retrieve()
                .toEntity(Map.class);

        assertThat(canceled.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(canceled.getBody().get("status")).isEqualTo("CANCEL_REQUESTED");
        Map detail = client().get().uri("/api/orders/{orderNo}", created.get("orderNo"))
                .header("X-Member-Id", String.valueOf(memberId))
                .retrieve()
                .body(Map.class);
        assertThat(detail.get("status")).isEqualTo("CANCEL_REQUESTED");
    }

    @Test
    @DisplayName("주문 항목이 비어 있으면 요청 검증 단계에서 400으로 거절한다")
    void rejectsEmptyItems() {
        Long memberId = fixtures.member();

        Map problem = rejectedOrder(memberId, Map.of("items", List.of(), "pointAmount", 0));

        assertThat(problem.get("title")).isEqualTo("Bad Request");
    }

    @Test
    @DisplayName("수량이 0인 항목이 있으면 요청 검증 단계에서 400으로 거절한다")
    void rejectsItemWithZeroQuantity() {
        Long memberId = fixtures.member();
        Product product = fixtures.product("키보드", 10_000, 10);

        Map problem = rejectedOrder(memberId, orderBody(product.getId(), 0));

        assertThat(problem.get("title")).isEqualTo("Bad Request");
    }

    @Test
    @DisplayName("상품 ID가 없는 항목이 있으면 요청 검증 단계에서 400으로 거절한다")
    void rejectsItemWithoutProductId() {
        Long memberId = fixtures.member();

        Map problem = rejectedOrder(memberId,
                Map.of("items", List.of(Map.of("quantity", 1)), "pointAmount", 0));

        assertThat(problem.get("title")).isEqualTo("Bad Request");
    }

}