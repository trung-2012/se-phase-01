package vn.edu.uet.cinema.business.audit;

import java.util.List;

public interface AuditLogRepository {

	AuditEvent save(AuditEvent event);

	List<AuditEvent> findRecent(int limit);
}
