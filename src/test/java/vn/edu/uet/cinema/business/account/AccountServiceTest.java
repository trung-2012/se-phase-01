package vn.edu.uet.cinema.business.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.edu.uet.cinema.business.ConflictException;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.audit.AuditEvent;
import vn.edu.uet.cinema.business.audit.AuditService;
import vn.edu.uet.cinema.business.audit.InMemoryAuditLogs;

class AccountServiceTest {

	private final InMemoryAccounts accounts = new InMemoryAccounts();
	private final InMemoryAuditLogs auditLogs = new InMemoryAuditLogs();
	private final AuditService audit = new AuditService(auditLogs);
	private final AccountService service = new AccountService(accounts, new PrefixHasher(), audit);

	@Test
	void registersCustomerWithNormalizedEmailAndHashedPassword() {
		Account account = service.registerCustomer("  Alice@Example.COM ", "secret123", " Alice ");

		assertThat(account.email()).isEqualTo("alice@example.com");
		assertThat(account.fullName()).isEqualTo("Alice");
		assertThat(account.role()).isEqualTo(Role.CUSTOMER);
		assertThat(account.passwordHash()).isEqualTo("hashed:secret123");
	}

	@Test
	void rejectsDuplicateEmailRegardlessOfCase() {
		service.registerCustomer("alice@example.com", "secret123", "Alice");

		assertThatThrownBy(() -> service.registerCustomer("ALICE@example.com", "other1234", "Alice 2"))
			.isInstanceOf(ConflictException.class);
	}

	@Test
	void authenticatesWithCorrectPasswordOnly() {
		Account registered = service.registerCustomer("alice@example.com", "secret123", "Alice");

		assertThat(service.authenticate("Alice@example.com", "secret123")).isEqualTo(registered);
		assertThatThrownBy(() -> service.authenticate("alice@example.com", "wrong"))
			.isInstanceOf(InvalidCredentialsException.class);
		assertThatThrownBy(() -> service.authenticate("nobody@example.com", "secret123"))
			.isInstanceOf(InvalidCredentialsException.class);
	}

	@Test
	void ensureAdminCreatesTheAdminOnceAndRotatesItsPassword() {
		service.ensureAdmin("Admin@Cinema.local", "admin-pass");
		service.ensureAdmin("admin@cinema.local", "rotated-pass");

		assertThat(accounts.size()).isEqualTo(1);
		assertThat(service.authenticate("admin@cinema.local", "rotated-pass").role()).isEqualTo(Role.ADMIN);
		assertThatThrownBy(() -> service.authenticate("admin@cinema.local", "admin-pass"))
			.isInstanceOf(InvalidCredentialsException.class);
	}

	@Test
	void ensureAdminRefusesToPromoteACustomer() {
		service.registerCustomer("boss@example.com", "secret123", "Boss");

		assertThatThrownBy(() -> service.ensureAdmin("boss@example.com", "admin-pass"))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void unknownEmailStillCostsAHashComparison() {
		CountingHasher hasher = new CountingHasher();
		AccountService counted = new AccountService(new InMemoryAccounts(), hasher);

		assertThatThrownBy(() -> counted.authenticate("nobody@example.com", "secret123"))
			.isInstanceOf(InvalidCredentialsException.class);
		assertThat(hasher.matchCalls).isEqualTo(1);
	}

	@Test
	void createsListsDisablesEnablesAdminsAndRecordsAuditTrail() {
		service.ensureAdmin("root@cinema.local", "root-pass");
		Account root = service.authenticate("root@cinema.local", "root-pass");

		Account ops = service.createAdmin(root.id(), " Ops@Cinema.local ", "ops-pass1", " Ops Admin ");
		assertThat(ops.role()).isEqualTo(Role.ADMIN);
		assertThat(ops.enabled()).isTrue();
		assertThat(ops.email()).isEqualTo("ops@cinema.local");
		assertThat(service.listAdmins()).extracting(Account::email)
			.containsExactly("ops@cinema.local", "root@cinema.local");

		Account disabled = service.setAdminEnabled(root.id(), ops.id(), false);
		assertThat(disabled.enabled()).isFalse();
		assertThatThrownBy(() -> service.authenticate("ops@cinema.local", "ops-pass1"))
			.isInstanceOf(InvalidCredentialsException.class);

		Account reenabled = service.setAdminEnabled(root.id(), ops.id(), true);
		assertThat(reenabled.enabled()).isTrue();
		assertThat(service.authenticate("ops@cinema.local", "ops-pass1").id()).isEqualTo(ops.id());

		List<AuditEvent> events = audit.listRecent(10);
		assertThat(events).extracting(AuditEvent::action)
			.containsExactly("ADMIN_ENABLED", "ADMIN_DISABLED", "ADMIN_CREATED", "ADMIN_BOOTSTRAPPED");
	}

	@Test
	void preventsDisablingSelfOrLastActiveAdmin() {
		service.ensureAdmin("root@cinema.local", "root-pass");
		Account root = service.authenticate("root@cinema.local", "root-pass");

		assertThatThrownBy(() -> service.setAdminEnabled(root.id(), root.id(), false))
			.isInstanceOf(ConflictException.class);

		UUID otherAdminId = UUID.randomUUID();
		assertThatThrownBy(() -> service.setAdminEnabled(otherAdminId, root.id(), false))
			.isInstanceOf(ConflictException.class);

		Account customer = service.registerCustomer("cust@example.com", "secret123", "Cust");
		assertThatThrownBy(() -> service.setAdminEnabled(root.id(), customer.id(), false))
			.isInstanceOf(NotFoundException.class);
	}

	@Test
	void rotatesAdminPasswordAtRuntimeWithoutRestartAndAllowsBlankBootstrapWhenActiveAdminExists() {
		service.bootstrapAdmin("root@cinema.local", "initial-pass");
		Account root = service.authenticate("root@cinema.local", "initial-pass");

		assertThatThrownBy(() -> service.changePassword(root.id(), "wrong-pass", "new-pass-123"))
			.isInstanceOf(InvalidCredentialsException.class);

		service.changePassword(root.id(), "initial-pass", "new-pass-123");
		assertThatThrownBy(() -> service.authenticate("root@cinema.local", "initial-pass"))
			.isInstanceOf(InvalidCredentialsException.class);
		assertThat(service.authenticate("root@cinema.local", "new-pass-123").id()).isEqualTo(root.id());

		// Restarting with blank ADMIN_PASSWORD succeeds because an active admin already exists.
		service.bootstrapAdmin("root@cinema.local", "");
		assertThat(audit.listRecent(10)).extracting(AuditEvent::action)
			.contains("ADMIN_PASSWORD_CHANGED");
	}

	@Test
	void blankBootstrapFailsWhenNoActiveAdminExists() {
        assertThatThrownBy(() -> service.bootstrapAdmin("root@cinema.local", ""))
                .isInstanceOf(IllegalStateException.class);
    }

	void customerStartsUnverifiedAndCanVerifyEmailWithToken() {
		Account registered = service.registerCustomer("alice@example.com", "secret123", "Alice");
		assertThat(registered.emailVerified()).isFalse();
		assertThat(registered.verificationToken()).isNotBlank();

		Account refreshed = service.requestVerification(registered.id());
		assertThat(refreshed.verificationToken()).isNotBlank();

		Account verified = service.verifyEmail(refreshed.verificationToken());
		assertThat(verified.emailVerified()).isTrue();
		assertThat(verified.verificationToken()).isNull();

		assertThatThrownBy(() -> service.requestVerification(verified.id()))
			.isInstanceOf(ConflictException.class);
	}

	private static class PrefixHasher implements PasswordHasher {

		public String hash(String rawPassword) {
			return "hashed:" + rawPassword;
		}

		public boolean matches(String rawPassword, String hash) {
			return hash.equals(hash(rawPassword));
		}
	}

	private static class CountingHasher extends PrefixHasher {

		int matchCalls;

		@Override
		public boolean matches(String rawPassword, String hash) {
			matchCalls++;
			return super.matches(rawPassword, hash);
		}
	}
}
