package vn.edu.uet.cinema.business.account;

import java.util.UUID;

public record Account(UUID id, String email, String passwordHash, String fullName, Role role, boolean enabled) {

	public Account(UUID id, String email, String passwordHash, String fullName, Role role) {
		this(id, email, passwordHash, fullName, role, true);
	}

	public Account withPasswordHash(String newPasswordHash) {
		return new Account(id, email, newPasswordHash, fullName, role, enabled);
	}

	public Account withEnabled(boolean newEnabled) {
		return new Account(id, email, passwordHash, fullName, role, newEnabled);
	}
}
