package com.commercehub.order.service;

import com.commercehub.order.repository.OrderRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReservationRecovery {
    private final OrderRepository orders;
    private final ReservationCoordinator coordinator;

    public ReservationRecovery(OrderRepository orders, ReservationCoordinator coordinator) {
        this.orders = orders;
        this.coordinator = coordinator;
    }

    @Scheduled(fixedDelayString = "${order.recovery-delay:5s}", initialDelayString = "${order.recovery-delay:5s}")
    public void recover() {
        orders.expireHolds();
        orders.due().forEach(coordinator::advance);
    }
}
