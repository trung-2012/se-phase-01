package vn.edu.uet.cinema.business.account;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.NotFoundException;

public class AccountService {

	private static final Duration VERIFICATION_TTL = Duration.ofHours(24);

	private final AccountRepository accounts;
	private final PasswordHasher passwordHasher;
	/** Checked against when the email is unknown, so both failure paths cost one hash comparison. */
	private final String dummyHash;

	public AccountService(AccountRepository accounts, PasswordHasher passwordHasher) {
		this.accounts = accounts;
		this.passwordHasher = passwordHasher;
		this.dummyHash = passwordHasher.hash("not-a-real-password");
	}

	/** Self-registration always creates an unverified Customer; Admins are seeded, never registered. */
	public Account registerCustomer(String email, String password, String fullName) {
		String normalizedEmail = normalize(email);
		if (accounts.existsByEmail(normalizedEmail)) {
			throw new EmailTakenException();
		}
		return accounts.save(new Account(UUID.randomUUID(), normalizedEmail, passwordHasher.hash(password),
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
				accounts.save(new Account(admin.id(), admin.email(), passwordHasher.hash(password), admin.fullName(),
					Role.ADMIN));
			}
			return;
		}
		try {
			accounts.save(new Account(UUID.randomUUID(), normalizedEmail, passwordHasher.hash(password),
				"Administrator", Role.ADMIN));
		} catch (EmailTakenException alreadyCreatedByAnotherInstance) {
			// Several instances starting together: whoever inserts first wins, that's fine.
		}
	}

	public Account authenticate(String email, String password) {
		Optional<Account> account = accounts.findByEmail(normalize(email));
		// Always hash-compare so an unknown email takes as long as a wrong password (no account enumeration by timing).
		boolean passwordMatches = passwordHasher.matches(password,
			account.map(Account::passwordHash).orElse(dummyHash));
		if (account.isEmpty() || !passwordMatches) {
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
