package vn.edu.uet.cinema.business.audit;

import java.util.ArrayList;
import java.util.List;

/** In-memory {@link AuditLogRepository} for business tests. */
public class InMemoryAuditLogs implements AuditLogRepository {

	private final List<AuditEvent> events = new ArrayList<>();

	@Override
	public AuditEvent save(AuditEvent event) {
		events.add(event);
		return event;
	}

	@Override
	public List<AuditEvent> findRecent(int limit) {
		List<AuditEvent> recent = new ArrayList<>();
		for (int i = events.size() - 1; i >= 0 && recent.size() < limit; i--) {
			recent.add(events.get(i));
		}
		return List.copyOf(recent);
	}
}
