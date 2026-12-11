package vn.edu.uet.cinema.business.account;

import java.time.Instant;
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
public record Account(
	UUID id,
	String email,
	String passwordHash,
	String fullName,
	Role role,
	boolean enabled,
	boolean emailVerified,
	String verificationToken,
	Instant verificationExpiresAt) {

	public Account(UUID id, String email, String passwordHash, String fullName, Role role) {
		this(id, email, passwordHash, fullName, role, true, true, null, null);
	}

	public Account(UUID id, String email, String passwordHash, String fullName, Role role, boolean enabled) {
		this(id, email, passwordHash, fullName, role, enabled, true, null, null);
	}

	public Account withPasswordHash(String newPasswordHash) {
		return new Account(id, email, newPasswordHash, fullName, role, enabled, emailVerified, verificationToken,
			verificationExpiresAt);
	}

	public Account withEnabled(boolean newEnabled) {
		return new Account(id, email, passwordHash, fullName, role, newEnabled, emailVerified, verificationToken,
			verificationExpiresAt);
	}

	public Account withVerification(String token, Instant expiresAt) {
		return new Account(id, email, passwordHash, fullName, role, enabled, false, token, expiresAt);
	}

	public Account verified() {
		return new Account(id, email, passwordHash, fullName, role, enabled, true, null, null);
	}
}
