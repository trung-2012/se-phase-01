package vn.edu.uet.cinema.persistence.audit;

import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import vn.edu.uet.cinema.business.audit.AuditEvent;
import vn.edu.uet.cinema.business.audit.AuditLogRepository;

@Repository
class JpaAuditLogRepository implements AuditLogRepository {

	private final AuditEventEntityRepository jpa;

	JpaAuditLogRepository(AuditEventEntityRepository jpa) {
		this.jpa = jpa;
	}

	@Override
	public AuditEvent save(AuditEvent event) {
		return jpa.saveAndFlush(AuditEventEntity.from(event)).toEvent();
	}

	@Override
	public List<AuditEvent> findRecent(int limit) {
		return jpa.findAllByOrderByOccurredAtDesc(PageRequest.of(0, limit)).stream()
			.map(AuditEventEntity::toEvent)
			.toList();
	}
}
