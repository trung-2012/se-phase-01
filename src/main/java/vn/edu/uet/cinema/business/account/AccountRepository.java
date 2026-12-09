package vn.edu.uet.cinema.business.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository {

	Optional<Account> findById(UUID id);

	Optional<Account> findByEmail(String email);

	Optional<Account> findByVerificationToken(String verificationToken);

	boolean existsByEmail(String email);

	List<Account> findByRole(Role role);

	long countByRoleAndEnabledTrue(Role role);

	/** @throws EmailTakenException if the email is already taken */
	Account save(Account account);
}
