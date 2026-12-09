package vn.edu.uet.cinema.business.account;

import java.util.List;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.audit.AuditService;

public class AccountService {

	private static final Duration VERIFICATION_TTL = Duration.ofHours(24);

	private final AccountRepository accounts;
	private final PasswordHasher passwordHasher;
	private final AuditService audit;
	/** Checked against when the email is unknown, so both failure paths cost one hash comparison. */
	private final String dummyHash;

	public AccountService(AccountRepository accounts, PasswordHasher passwordHasher) {
		this(accounts, passwordHasher, AuditService.noop());
	}

	public AccountService(AccountRepository accounts, PasswordHasher passwordHasher, AuditService audit) {
		this.accounts = accounts;
		this.passwordHasher = passwordHasher;
		this.audit = audit;
		this.dummyHash = passwordHasher.hash("not-a-real-password");
	}

	/** Self-registration always creates an unverified Customer; Admins are seeded or created by an existing Admin. */
	public Account registerCustomer(String email, String password, String fullName) {
		String normalizedEmail = normalize(email);
		if (accounts.existsByEmail(normalizedEmail)) {
			throw new EmailTakenException();
		}
		return accounts.save(new Account(UUID.randomUUID(), normalizedEmail, passwordHasher.hash(password),
			fullName.strip(), Role.CUSTOMER, true));
	}

	/**
	 * Seeds or updates the bootstrap Admin when {@code ADMIN_PASSWORD} is configured.
	 * If {@code password} is blank, startup succeeds as long as at least one active Admin already exists in storage.
	 */
	public void bootstrapAdmin(String email, String password) {
		if (password == null || password.isBlank()) {
			if (accounts.countByRoleAndEnabledTrue(Role.ADMIN) == 0) {
				throw new IllegalStateException("ADMIN_PASSWORD must be set when no active admin exists");
			}
			return;
		}
		ensureAdmin(email, password);
			fullName.strip(), Role.CUSTOMER, true, false, UUID.randomUUID().toString(),
			Instant.now().plus(VERIFICATION_TTL)));
	}

	public Account requestVerification(UUID accountId) {
		Account account = get(accountId);
		if (account.emailVerified()) {
			throw new ConflictException("Email is already verified");
		}
		return accounts.save(account.withVerification(UUID.randomUUID().toString(),
			Instant.now().plus(VERIFICATION_TTL)));
	}

	public Account verifyEmail(String token) {
		Account account = accounts.findByVerificationToken(token.strip())
			.orElseThrow(() -> new NotFoundException("Verification token not found"));
		if (account.verificationExpiresAt() == null || Instant.now().isAfter(account.verificationExpiresAt())) {
			throw new ConflictException("Verification token has expired");
		}
		return accounts.save(account.verified());
	}

	/**
	 * Makes the configured Admin exist with exactly the configured password, so changing ADMIN_PASSWORD and
	 * restarting rotates it; the old password stops working.
	 */
	public void ensureAdmin(String email, String password) {
		String normalizedEmail = normalize(email);
		Optional<Account> existing = accounts.findByEmail(normalizedEmail);
		if (existing.isPresent()) {
			Account admin = existing.get();
			if (admin.role() != Role.ADMIN) {
				throw new IllegalStateException("Configured admin email belongs to a " + admin.role() + " account");
			}
			if (!passwordHasher.matches(password, admin.passwordHash())) {
				accounts.save(admin.withPasswordHash(passwordHasher.hash(password)));
				audit.record(null, "ADMIN_BOOTSTRAP_ROTATED", "ACCOUNT", admin.id(), "email=" + admin.email());
			}
			return;
		}
		try {
			Account created = accounts.save(new Account(UUID.randomUUID(), normalizedEmail,
				passwordHasher.hash(password), "Administrator", Role.ADMIN, true));
			audit.record(null, "ADMIN_BOOTSTRAPPED", "ACCOUNT", created.id(), "email=" + created.email());
		} catch (EmailTakenException alreadyCreatedByAnotherInstance) {
			// Several instances starting together: whoever inserts first wins, that's fine.
		}
	}

	public Account createAdmin(UUID actorId, String email, String password, String fullName) {
		String normalizedEmail = normalize(email);
		if (accounts.existsByEmail(normalizedEmail)) {
			throw new EmailTakenException();
		}
		Account created = accounts.save(new Account(UUID.randomUUID(), normalizedEmail, passwordHasher.hash(password),
			fullName.strip(), Role.ADMIN, true));
		audit.record(actorId, "ADMIN_CREATED", "ACCOUNT", created.id(), "email=" + created.email());
		return created;
	}

	public List<Account> listAdmins() {
		return accounts.findByRole(Role.ADMIN);
	}

	public Account setAdminEnabled(UUID actorId, UUID targetAdminId, boolean enabled) {
		Account target = accounts.findById(targetAdminId)
			.filter(account -> account.role() == Role.ADMIN)
			.orElseThrow(() -> new NotFoundException("Admin account not found"));
		if (!enabled) {
			if (target.id().equals(actorId)) {
				throw new ConflictException("Cannot disable your own admin account");
			}
			if (target.enabled() && accounts.countByRoleAndEnabledTrue(Role.ADMIN) <= 1) {
				throw new ConflictException("Cannot disable the last active admin");
			}
		}
		if (target.enabled() == enabled) {
			return target;
		}
		Account updated = accounts.save(target.withEnabled(enabled));
		audit.record(actorId, enabled ? "ADMIN_ENABLED" : "ADMIN_DISABLED", "ACCOUNT", updated.id(),
			"email=" + updated.email());
		return updated;
	}

	public void changePassword(UUID accountId, String currentPassword, String newPassword) {
		Account account = get(accountId);
		if (!passwordHasher.matches(currentPassword, account.passwordHash())) {
			throw new InvalidCredentialsException();
		}
		accounts.save(account.withPasswordHash(passwordHasher.hash(newPassword)));
		if (account.role() == Role.ADMIN) {
			audit.record(accountId, "ADMIN_PASSWORD_CHANGED", "ACCOUNT", accountId, "email=" + account.email());
		}
	}

	public Account authenticate(String email, String password) {
		Optional<Account> account = accounts.findByEmail(normalize(email));
		// Always hash-compare so an unknown email takes as long as a wrong password (no account enumeration by timing).
		boolean passwordMatches = passwordHasher.matches(password,
			account.map(Account::passwordHash).orElse(dummyHash));
		if (account.isEmpty() || !passwordMatches || !account.get().enabled()) {
			throw new InvalidCredentialsException();
		}
		return account.get();
	}

	public Account get(UUID id) {
		return accounts.findById(id).orElseThrow(() -> new NotFoundException("Account not found"));
	}

	private static String normalize(String email) {
		return email.strip().toLowerCase(Locale.ROOT);
	}
}
