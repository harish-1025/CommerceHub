package com.commercehub.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.commercehub.order.client.ReservationClient;
import com.commercehub.order.entity.*;
import com.commercehub.order.exception.CheckoutConflict;
import com.commercehub.order.exception.DependencyException;
import com.commercehub.order.repository.OrderRepository;
import com.commercehub.order.service.OrderPaymentService;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderPaymentServiceTests {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final ReservationClient inventory = mock(ReservationClient.class);
    private final OrderPaymentService service = new OrderPaymentService(orders, inventory);
    private final UUID id = UUID.randomUUID();
    private final Shopper owner = new Shopper("https://issuer.example", UUID.randomUUID().toString());
    private final BigDecimal total = new BigDecimal("10.00");

    @Test
    void inventoryOutcomeDecidesWhetherALateCaptureIsConfirmedOrRefunded() {
        for (String receipt : List.of("COMMITTED", "EXPIRED", "RELEASED")) {
            var original = order(OrderStatus.EXPIRED);
            var next = receipt.equals("COMMITTED") ? OrderStatus.CONFIRMED : OrderStatus.REFUND_PENDING;
            when(orders.owned(owner, id)).thenReturn(Optional.of(original));
            when(inventory.settle(original, true)).thenReturn(new ReservationClient.Receipt(id, id.toString(), receipt,
                    Instant.now().minusSeconds(1), Map.of("BOOK", 1)));
            when(orders.get(id)).thenReturn(order(next));
            assertThat(service.settle(owner, id, OrderPaymentService.Signal.CAPTURED, total, "INR")).isEqualTo(next);
            verify(orders, atLeastOnce()).storePaymentOutcome(id, next);
        }
    }

    @Test
    void uncertainInventoryAndWrongAmountsCannotConfirmAnOrder() {
        var original = order(OrderStatus.AWAITING_PAYMENT);
        when(orders.owned(owner, id)).thenReturn(Optional.of(original));
        assertThatThrownBy(() -> service.settle(owner, id, OrderPaymentService.Signal.CAPTURED, BigDecimal.ONE, "INR"))
                .isInstanceOf(CheckoutConflict.class);
        verifyNoInteractions(inventory);
        when(inventory.settle(original, true)).thenThrow(new DependencyException("Inventory Service"));
        assertThatThrownBy(() -> service.settle(owner, id, OrderPaymentService.Signal.CAPTURED, total, "INR"))
                .isInstanceOf(DependencyException.class);
        verify(orders, never()).storePaymentOutcome(any(), any());
    }

    private Order order(OrderStatus status) {
        return new Order(id, status, Instant.now(), Instant.now().plusSeconds(30), "INR", total, List.of());
    }
}
