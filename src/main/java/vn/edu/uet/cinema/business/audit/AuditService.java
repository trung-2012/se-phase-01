package vn.edu.uet.cinema.business.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Records and queries immutable audit trail entries for administrative operations. */
public class AuditService {

	private static final int DEFAULT_LIMIT = 50;
	private static final int MAX_LIMIT = 200;

	private final AuditLogRepository auditLogs;

	public AuditService(AuditLogRepository auditLogs) {
		this.auditLogs = auditLogs;
	}

	/** Returns a no-op instance for unit tests that do not exercise auditing. */
	public static AuditService noop() {
		return new AuditService(new AuditLogRepository() {
			@Override
			public AuditEvent save(AuditEvent event) {
				return event;
			}

			@Override
			public List<AuditEvent> findRecent(int limit) {
				return List.of();
			}
		});
	}

	public AuditEvent record(UUID actorId, String action, String targetType, UUID targetId, String details) {
		return auditLogs.save(new AuditEvent(
			UUID.randomUUID(),
			actorId,
			action,
			targetType,
			targetId,
			details,
			Instant.now()));
	}

	public List<AuditEvent> listRecent(Integer limit) {
		int bounded = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);
		return auditLogs.findRecent(bounded);
	}
}
