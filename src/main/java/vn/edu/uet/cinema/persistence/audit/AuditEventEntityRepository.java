package vn.edu.uet.cinema.persistence.audit;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface AuditEventEntityRepository extends JpaRepository<AuditEventEntity, UUID> {

	List<AuditEventEntity> findAllByOrderByOccurredAtDesc(Pageable pageable);
}
