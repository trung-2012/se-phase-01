package vn.edu.uet.cinema.api.account;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.uet.cinema.business.account.Account;
import vn.edu.uet.cinema.business.account.AccountService;
import vn.edu.uet.cinema.business.audit.AuditEvent;
import vn.edu.uet.cinema.business.audit.AuditService;
import vn.edu.uet.cinema.config.OpenApiConfig;

@RestController
@Tag(name = "Admins", description = "Admin account lifecycle management and audit log.")
class AdminController {

	private final AccountService accounts;
	private final AuditService audit;

	AdminController(AccountService accounts, AuditService audit) {
		this.accounts = accounts;
		this.audit = audit;
	}

	@GetMapping("/api/admins")
	@Operation(summary = "List admin accounts", description = "Returns all admin accounts ordered by email. Requires ADMIN.")
	@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
	List<AdminResponse> listAdmins() {
		return accounts.listAdmins().stream().map(AdminResponse::from).toList();
	}

	@PostMapping("/api/admins")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create an admin account", description = "Creates a new active ADMIN account and records an audit "
		+ "entry. Requires ADMIN. Returns 409 if the email is already registered.")
	@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
	AdminResponse createAdmin(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateAdminRequest request) {
		Account created = accounts.createAdmin(UUID.fromString(jwt.getSubject()), request.email(), request.password(),
			request.fullName());
		return AdminResponse.from(created);
	}

	@PostMapping("/api/admins/{id}/enable")
	@Operation(summary = "Enable an admin account", description = "Re-enables a disabled ADMIN account and records an audit "
		+ "entry. Requires ADMIN.")
	@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
	AdminResponse enableAdmin(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return AdminResponse.from(accounts.setAdminEnabled(UUID.fromString(jwt.getSubject()), id, true));
	}

	@PostMapping("/api/admins/{id}/disable")
	@Operation(summary = "Disable an admin account", description = "Disables an ADMIN account so it can no longer log in "
		+ "and records an audit entry. Cannot disable your own account or the last active admin.")
	@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
	AdminResponse disableAdmin(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return AdminResponse.from(accounts.setAdminEnabled(UUID.fromString(jwt.getSubject()), id, false));
	}

	@GetMapping("/api/audit-logs")
	@Operation(summary = "List recent audit logs", description = "Returns recent administrative audit events ordered newest "
		+ "first. Requires ADMIN.")
	@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
	List<AuditEventResponse> listAuditLogs(
		@RequestParam(required = false) @Min(1) @Max(200)
		@Schema(description = "Maximum number of events to return (1-200, default 50).", example = "50") Integer limit) {
		return audit.listRecent(limit).stream().map(AuditEventResponse::from).toList();
	}

	@Schema(name = "CreateAdminRequest")
	record CreateAdminRequest(
		@NotBlank(message = "Email is required") @Email(message = "Email must be valid")
		@Size(max = 255, message = "Email is not allowed")
		@Schema(description = "Nonblank email address for the new admin.", minLength = 1,
			example = "ops-admin@cinema.local") String email,
		@NotBlank(message = "Password is required")
		@Size(min = 8, message = "Password must be at least 8 characters") @RegistrationPasswordLimit
		@Schema(description = "Password with a minimum length of 8 characters.", minLength = 8,
			example = "correctHorseBatteryStaple") String password,
		@NotBlank(message = "Full name is required") @Size(max = 255, message = "Full name is not allowed")
		@Schema(description = "Admin's nonblank full name.", minLength = 1, example = "Ops Admin") String fullName) {
	}

	record AdminResponse(
		@Schema(description = "Admin account identifier.", example = "550e8400-e29b-41d4-a716-446655440000") UUID id,
		@Schema(description = "Normalized email address.", example = "ops-admin@cinema.local") String email,
		@Schema(description = "Admin's full name.", example = "Ops Admin") String fullName,
		@Schema(description = "Account role.", example = "ADMIN") String role,
		@Schema(description = "Whether the admin account is active.", example = "true") boolean enabled) {

		static AdminResponse from(Account account) {
			return new AdminResponse(account.id(), account.email(), account.fullName(), account.role().name(),
				account.enabled());
		}
	}

	record AuditEventResponse(
		@Schema(description = "Audit event identifier.") UUID id,
		@Schema(description = "Actor account ID (null for system bootstrap events).") UUID actorId,
		@Schema(description = "Action performed.", example = "ADMIN_CREATED") String action,
		@Schema(description = "Target entity type.", example = "ACCOUNT") String targetType,
		@Schema(description = "Target entity ID.") UUID targetId,
		@Schema(description = "Additional event details.", example = "email=ops-admin@cinema.local") String details,
		@Schema(description = "UTC timestamp when the event occurred.") Instant occurredAt) {

		static AuditEventResponse from(AuditEvent event) {
			return new AuditEventResponse(event.id(), event.actorId(), event.action(), event.targetType(),
				event.targetId(), event.details(), event.occurredAt());
		}
	}
}
