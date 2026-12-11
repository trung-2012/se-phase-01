package vn.edu.uet.cinema.business.audit;

import java.time.Instant;
import java.util.UUID;

public record AuditEvent(
	UUID id,
	UUID actorId,
	String action,
	String targetType,
	UUID targetId,
	String details,
	Instant occurredAt) {
}
