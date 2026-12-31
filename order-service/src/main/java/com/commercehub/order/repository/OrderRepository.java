package com.commercehub.order.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.commercehub.order.dto.OrderSummary;
import com.commercehub.order.entity.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class OrderRepository {
    private static final String HEADER = """
            SELECT id, created_at, reservation_expires_at, currency, subtotal,
                   COALESCE((SELECT outcome FROM order_payment_outcomes WHERE order_id = orders.id),
                        CASE WHEN status = 'AWAITING_PAYMENT' AND reservation_expires_at <= now()
                        THEN 'EXPIRED' ELSE status END) AS status
            FROM orders
            """;
    private final JdbcClient db;

    public OrderRepository(JdbcClient db) {
        this.db = db;
    }

    public Optional<Order> byKey(Shopper owner, UUID key) {
        return db.sql(HEADER + " WHERE issuer = ? AND subject = ? AND checkout_key = ?")
                .params(owner.issuer(), owner.subject(), key).query(this::summary).optional().map(this::withItems);
    }

    public Optional<Order> owned(Shopper owner, UUID id) {
        return db.sql(HEADER + " WHERE issuer = ? AND subject = ? AND id = ?")
                .params(owner.issuer(), owner.subject(), id).query(this::summary).optional().map(this::withItems);
    }

    public List<OrderSummary> list(Shopper owner, int page, int size) {
        return db.sql(HEADER + " WHERE issuer = ? AND subject = ? ORDER BY created_at DESC, id LIMIT ? OFFSET ?")
                .params(owner.issuer(), owner.subject(), size, (long) page * size).query(this::summary).list();
    }

    public Order get(UUID id) {
        return withItems(db.sql(HEADER + " WHERE id = ?").param(id).query(this::summary).single());
    }

    @Transactional
    public Order create(Shopper owner, UUID key, UUID newId, String currency, List<OrderItem> items) {
        var subtotal = items.stream().map(OrderItem::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        int inserted = db.sql("""
                INSERT INTO orders (id, issuer, subject, checkout_key, status, currency, subtotal)
                VALUES (?, ?, ?, ?, 'PENDING_RESERVATION', ?, ?)
                ON CONFLICT (issuer, subject, checkout_key) DO NOTHING
                """).params(newId, owner.issuer(), owner.subject(), key, currency, subtotal).update();
        if (inserted == 1) {
            for (var item : items) {
                db.sql("""
                        INSERT INTO order_items (order_id, product_id, sku, name, quantity, unit_price)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """).params(newId, item.productId(), item.sku(), item.name(), item.quantity(), item.unitPrice()).update();
            }
        }
        return byKey(owner, key).orElseThrow();
    }

    public List<UUID> due() {
        return db.sql("""
                SELECT id FROM orders WHERE status = 'PENDING_RESERVATION' AND next_attempt_at <= now()
                ORDER BY next_attempt_at, id LIMIT 25
                """).query(UUID.class).list();
    }

    public boolean claim(UUID id, UUID token) {
        return db.sql("""
                UPDATE orders SET attempt_token = ?, next_attempt_at = now() + interval '30 seconds'
                WHERE id = ? AND status = 'PENDING_RESERVATION' AND next_attempt_at <= now()
                """).params(token, id).update() == 1;
    }

    public void defer(UUID id, UUID token) {
        db.sql("""
                UPDATE orders SET attempt_token = NULL, next_attempt_at = now() + interval '3 seconds'
                WHERE id = ? AND attempt_token = ?
                """).params(id, token).update();
    }

    public void finish(UUID id, UUID token, OrderStatus status, Instant expiry) {
        db.sql("""
                UPDATE orders SET status = :status, reservation_expires_at = :expiry, attempt_token = NULL
                WHERE id = :id AND attempt_token = :token
                """).param("status", status.name()).param("expiry", expiry == null ? null : Timestamp.from(expiry))
                .param("id", id).param("token", token).update();
    }

    public void expireHolds() {
        db.sql("""
                UPDATE orders SET status = 'EXPIRED' WHERE status = 'AWAITING_PAYMENT' AND reservation_expires_at <= now()
                AND NOT EXISTS (SELECT 1 FROM order_payment_outcomes WHERE order_id = orders.id)
                """)
                .update();
    }

    public void storePaymentOutcome(UUID id, OrderStatus outcome) {
        // Only an accepted state transition produces an event. Both inserts commit together.
        db.sql("""
                WITH changed AS (
                INSERT INTO order_payment_outcomes (order_id, outcome) VALUES (?, ?)
                ON CONFLICT (order_id) DO UPDATE SET outcome = EXCLUDED.outcome
                WHERE (order_payment_outcomes.outcome = 'PAYMENT_CANCELLED' AND EXCLUDED.outcome = 'REFUND_PENDING')
                   OR (order_payment_outcomes.outcome = 'REFUND_PENDING' AND EXCLUDED.outcome = 'REFUNDED')
                RETURNING order_id, outcome
                )
                INSERT INTO order_outbox (order_id, event_type)
                SELECT order_id, CASE outcome WHEN 'CONFIRMED' THEN 'OrderConfirmed' ELSE 'OrderRefunded' END
                  FROM changed WHERE outcome IN ('CONFIRMED','REFUNDED')
                """).params(id, outcome.name()).update();
    }

    private Order withItems(OrderSummary order) {
        var items = db.sql("""
                SELECT product_id, sku, name, quantity, unit_price FROM order_items WHERE order_id = ? ORDER BY product_id
                """).param(order.id()).query((row, index) -> new OrderItem(row.getLong("product_id"),
                        row.getString("sku"), row.getString("name"), row.getInt("quantity"), row.getBigDecimal("unit_price"))).list();
        return new Order(order.id(), order.status(), order.createdAt(), order.reservationExpiresAt(),
                order.currency(), order.subtotal(), items);
    }

    private OrderSummary summary(ResultSet row, int index) throws SQLException {
        Timestamp expires = row.getTimestamp("reservation_expires_at");
        return new OrderSummary(row.getObject("id", UUID.class), OrderStatus.valueOf(row.getString("status")),
                row.getTimestamp("created_at").toInstant(), expires == null ? null : expires.toInstant(),
                row.getString("currency"), row.getBigDecimal("subtotal"));
    }
}
