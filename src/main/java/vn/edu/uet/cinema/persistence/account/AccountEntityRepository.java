package vn.edu.uet.cinema.persistence.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.edu.uet.cinema.business.account.Role;

interface AccountEntityRepository extends JpaRepository<AccountEntity, UUID> {

	Optional<AccountEntity> findByEmail(String email);

	Optional<AccountEntity> findByVerificationToken(String verificationToken);

	boolean existsByEmail(String email);

	List<AccountEntity> findByRoleOrderByEmailAsc(Role role);

	long countByRoleAndEnabledTrue(Role role);
}
