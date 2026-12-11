package vn.edu.uet.cinema.persistence.audit;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import vn.edu.uet.cinema.business.audit.AuditEvent;

@Entity
@Table(name = "audit_log")
class AuditEventEntity {

	@Id
	private UUID id;
	private UUID actorId;
	private String action;
	private String targetType;
	private UUID targetId;
	private String details;
	private Instant occurredAt;

	protected AuditEventEntity() {
	}

	static AuditEventEntity from(AuditEvent event) {
		AuditEventEntity entity = new AuditEventEntity();
		entity.id = event.id();
		entity.actorId = event.actorId();
		entity.action = event.action();
		entity.targetType = event.targetType();
		entity.targetId = event.targetId();
		entity.details = event.details();
		entity.occurredAt = event.occurredAt();
		return entity;
	}

	AuditEvent toEvent() {
		return new AuditEvent(id, actorId, action, targetType, targetId, details, occurredAt);
	}
}
