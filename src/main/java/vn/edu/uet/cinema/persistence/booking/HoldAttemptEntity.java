package vn.edu.uet.cinema.persistence.booking;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "hold_attempt")
class HoldAttemptEntity {

	@Id
	private UUID id;
	private UUID customerId;
	private UUID showtimeId;
	private Instant createdAt;

	protected HoldAttemptEntity() {
	}

	HoldAttemptEntity(UUID id, UUID customerId, UUID showtimeId, Instant createdAt) {
		this.id = id;
		this.customerId = customerId;
		this.showtimeId = showtimeId;
		this.createdAt = createdAt;
	}
}
