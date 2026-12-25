package com.example.procurement_backend.common.audit;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/**
 * Sets PostgreSQL transaction-local session variables read by the audit triggers
 * (audit.current_actor() and audit.current_client_ip()).
 */
@Component
public class AuditContext {

    @PersistenceContext
    private EntityManager entityManager;

    public void setActor(Long actorUserId, String clientIp) {
        String actorValue = actorUserId == null ? "" : actorUserId.toString();
        String ipValue = clientIp == null ? "" : clientIp;

        entityManager.createNativeQuery("SELECT set_config('app.current_user_id', :actor, true)")
                .setParameter("actor", actorValue)
                .getSingleResult();

        entityManager.createNativeQuery("SELECT set_config('app.client_ip', :ip, true)")
                .setParameter("ip", ipValue)
                .getSingleResult();
    }
}
