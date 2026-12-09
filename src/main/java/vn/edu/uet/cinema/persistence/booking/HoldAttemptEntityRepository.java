package vn.edu.uet.cinema.persistence.booking;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface HoldAttemptEntityRepository extends JpaRepository<HoldAttemptEntity, UUID> {

	long countByCustomerIdAndCreatedAtGreaterThanEqual(UUID customerId, Instant since);
}
