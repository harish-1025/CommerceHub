package com.commercehub.notification.repository;

import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import com.commercehub.notification.entity.Delivery;
import com.commercehub.notification.entity.OrderEvent;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationRepository {
    private final JdbcClient db;

    public NotificationRepository(JdbcClient db) { this.db = db; }

    public void enqueue(OrderEvent e) {
        db.sql("""
                INSERT INTO notifications(event_id,order_id,event_type,account_id,occurred_at) VALUES (?,?,?,?,?)
                ON CONFLICT DO NOTHING
                """).params(e.eventId(), e.orderId(), e.type().name(), e.accountId(), Timestamp.from(e.occurredAt())).update();
    }

    public Optional<Delivery> claim() {
        return db.sql("""
                UPDATE notifications SET status='RESOLVING', attempts=attempts+1, lease=gen_random_uuid(),
                    next_attempt_at=now()+interval '60 seconds'
                WHERE event_id=(SELECT event_id FROM notifications
                    WHERE status IN ('PENDING','RESOLVING') AND next_attempt_at<=now()
                    ORDER BY next_attempt_at,event_id LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING event_id,order_id,event_type,account_id,lease
                """).query((r, i) -> new Delivery(r.getObject("event_id", UUID.class), r.getObject("order_id", UUID.class),
                        OrderEvent.Kind.valueOf(r.getString("event_type")), r.getObject("account_id", UUID.class),
                        r.getObject("lease", UUID.class))).optional();
    }

    public boolean beginSend(Delivery d) {
        return db.sql("""
                UPDATE notifications SET status='SENDING', next_attempt_at=now()+interval '60 seconds', reason=NULL
                WHERE event_id=? AND lease=? AND status='RESOLVING'
                """).params(d.eventId(), d.lease()).update() == 1;
    }

    public void retryPreparation(Delivery d) {
        db.sql("""
                UPDATE notifications SET status=CASE WHEN attempts>=8 THEN 'FAILED' ELSE 'PENDING' END,
                    next_attempt_at=now()+least(300, power(2,least(attempts,8))::int)*interval '1 second',
                    reason='Unable to resolve recipient or connect to SMTP', lease=NULL
                WHERE event_id=? AND lease=? AND status='RESOLVING'
                """).params(d.eventId(), d.lease()).update();
    }

    public void accepted(Delivery d) {
        db.sql("""
                UPDATE notifications SET status='SENT', accepted_at=now(), lease=NULL, reason=NULL
                WHERE event_id=? AND lease=? AND status IN ('SENDING','UNCERTAIN')
                """).params(d.eventId(), d.lease()).update();
    }

    public void uncertain(Delivery d) {
        db.sql("""
                UPDATE notifications SET status='UNCERTAIN', reason='SMTP acceptance unknown'
                WHERE event_id=? AND lease=? AND status='SENDING'
                """).params(d.eventId(), d.lease()).update();
    }

    public void recoverInterruptedSends() {
        db.sql("""
                UPDATE notifications SET status='UNCERTAIN', reason='Worker stopped during SMTP handoff'
                WHERE status='SENDING' AND next_attempt_at<=now()
                """).update();
    }
}
