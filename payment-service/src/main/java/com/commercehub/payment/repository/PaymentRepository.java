package com.commercehub.payment.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.commercehub.payment.entity.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PaymentRepository {
    private final JdbcClient db;
    public PaymentRepository(JdbcClient db) { this.db = db; }

    public void insert(Payment p) {
        db.sql("""
                INSERT INTO payments(order_id, issuer, subject, amount, currency, hold_until, state, next_run)
                VALUES (?, ?, ?, ?, ?, ?, 'CREATING', now()) ON CONFLICT (order_id) DO NOTHING
                """).params(p.orderId(), p.issuer(), p.subject(), p.amount(), p.currency(), Timestamp.from(p.holdUntil())).update();
    }

    public Optional<Payment> owned(UUID id, String issuer, String subject) {
        return db.sql("SELECT * FROM payments WHERE order_id=? AND issuer=? AND subject=?")
                .params(id, issuer, subject).query(this::map).optional();
    }

    public Payment get(UUID id) {
        return db.sql("SELECT * FROM payments WHERE order_id=?").param(id).query(this::map).single();
    }

    public List<UUID> due() {
        return db.sql("""
                SELECT order_id FROM payments WHERE next_run <= now() AND (lease_until IS NULL OR lease_until <= now())
                ORDER BY next_run LIMIT 25
                """).query(UUID.class).list();
    }

    public boolean claim(UUID id, UUID token) {
        return db.sql("""
                UPDATE payments SET lease=?, lease_until=now()+interval '45 seconds',
                    state=CASE WHEN paid_notice AND state IN ('UNPAID','CLOSED') THEN 'OPEN' ELSE state END,
                    paid_notice=false
                WHERE order_id=? AND next_run<=now() AND (lease_until IS NULL OR lease_until<=now())
                """).params(token, id).update() == 1;
    }

    public void save(Payment p, UUID token, Instant next) {
        db.sql("""
                UPDATE payments SET state=CASE WHEN paid_notice AND :state IN ('CLOSED','UNPAID') THEN 'OPEN' ELSE :state END,
                link_id=COALESCE(:link,link_id), checkout_url=:url, charge_id=:charge, refund_id=:refund,
                next_run=CASE WHEN paid_notice AND :state IN ('CLOSED','UNPAID','OPEN','CREATING') THEN now() ELSE :next END, lease=NULL, lease_until=NULL WHERE order_id=:id AND lease=:token
                """).param("state", p.state().name()).param("link", p.linkId()).param("url", p.checkoutUrl())
                .param("charge", p.chargeId()).param("refund", p.refundId()).param("id", p.orderId()).param("token", token)
                .param("next", next == null ? null : Timestamp.from(next)).update();
    }

    @Transactional
    public void notifyLink(String eventId, UUID reference, String linkId, boolean paid) {
        int inserted = db.sql("""
                INSERT INTO payment_events(event_id, order_id)
                SELECT ?, order_id FROM payments WHERE order_id=? AND (link_id IS NULL OR link_id=?)
                ON CONFLICT (event_id) DO NOTHING
                """).params(eventId, reference, linkId).update();
        if (inserted == 1) {
            db.sql("""
                    UPDATE payments SET next_run=now(), paid_notice=(paid_notice OR ?),
                        state=CASE WHEN lease IS NULL AND state IN ('UNPAID','CLOSED') THEN 'OPEN' ELSE state END,
                        link_id=COALESCE(link_id, ?)
                    WHERE order_id=? AND (state IN ('CREATING','OPEN') OR (state IN ('UNPAID','CLOSED') AND ?))
                    """).params(paid, linkId, reference, paid).update();
        }
    }

    private Payment map(ResultSet row, int index) throws SQLException {
        return new Payment(row.getObject("order_id", UUID.class), row.getString("issuer"), row.getString("subject"),
                row.getLong("amount"), row.getString("currency"), row.getTimestamp("hold_until").toInstant(),
                PaymentState.valueOf(row.getString("state")), row.getString("link_id"), row.getString("checkout_url"),
                row.getString("charge_id"), row.getString("refund_id"));
    }
}
