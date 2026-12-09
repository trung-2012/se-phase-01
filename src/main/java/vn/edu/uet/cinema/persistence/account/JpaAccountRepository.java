package vn.edu.uet.cinema.persistence.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import vn.edu.uet.cinema.business.account.Account;
import vn.edu.uet.cinema.business.account.AccountRepository;
import vn.edu.uet.cinema.business.account.EmailTakenException;
import vn.edu.uet.cinema.business.account.Role;

@Repository
class JpaAccountRepository implements AccountRepository {

	private final AccountEntityRepository jpa;

	JpaAccountRepository(AccountEntityRepository jpa) {
		this.jpa = jpa;
	}

	@Override
	public Optional<Account> findById(UUID id) {
		return jpa.findById(id).map(AccountEntity::toAccount);
	}

	@Override
	public Optional<Account> findByEmail(String email) {
		return jpa.findByEmail(email).map(AccountEntity::toAccount);
	}

	@Override
	public Optional<Account> findByVerificationToken(String verificationToken) {
		return jpa.findByVerificationToken(verificationToken).map(AccountEntity::toAccount);
	}

	@Override
	public boolean existsByEmail(String email) {
		return jpa.existsByEmail(email);
	}

	@Override
	public List<Account> findByRole(Role role) {
		return jpa.findByRoleOrderByEmailAsc(role).stream().map(AccountEntity::toAccount).toList();
	}

	@Override
	public long countByRoleAndEnabledTrue(Role role) {
		return jpa.countByRoleAndEnabledTrue(role);
	}

	@Override
	public Account save(Account account) {
		try {
			return jpa.saveAndFlush(AccountEntity.from(account)).toAccount();
		} catch (DataIntegrityViolationException e) {
			// Two registrations with the same email raced past existsByEmail; the unique constraint decides.
			throw new EmailTakenException();
		}
	}
}
