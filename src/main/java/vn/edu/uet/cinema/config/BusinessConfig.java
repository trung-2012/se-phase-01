package vn.edu.uet.cinema.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.edu.uet.cinema.business.account.AccountRepository;
import vn.edu.uet.cinema.business.account.AccountService;
import vn.edu.uet.cinema.business.account.PasswordHasher;
import vn.edu.uet.cinema.business.audit.AuditLogRepository;
import vn.edu.uet.cinema.business.audit.AuditService;
import vn.edu.uet.cinema.business.auditorium.AuditoriumRepository;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.booking.BookingRepository;
import vn.edu.uet.cinema.business.booking.BookingService;
import vn.edu.uet.cinema.business.booking.HoldRateLimiter;
import vn.edu.uet.cinema.business.payment.PaymentGateway;
import vn.edu.uet.cinema.business.payment.PaymentProcessor;
import vn.edu.uet.cinema.business.payment.PaymentTransactionRepository;
import vn.edu.uet.cinema.business.cinema.CinemaRepository;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.MovieRepository;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.showtime.SeatOccupancyReader;
import vn.edu.uet.cinema.business.showtime.ShowtimeRepository;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;

/** Business services carry no Spring annotations (ADR 0001), so they are wired here. */
@Configuration
class BusinessConfig {

	@Bean
	AuditService auditService(AuditLogRepository auditLogs) {
		return new AuditService(auditLogs);
	}

	@Bean
	AccountService accountService(AccountRepository accounts, PasswordHasher passwordHasher, AuditService audit) {
		return new AccountService(accounts, passwordHasher, audit);
	}

	@Bean
	MovieService movieService(MovieRepository movies, ShowtimeRepository showtimes) {
		return new MovieService(movies, showtimes);
	}

	@Bean
	CinemaService cinemaService(CinemaRepository cinemas, AuditoriumRepository auditoriums) {
		return new CinemaService(cinemas, auditoriums);
	}

	@Bean
	AuditoriumService auditoriumService(CinemaService cinemas, AuditoriumRepository auditoriums,
		ShowtimeRepository showtimes) {
		return new AuditoriumService(cinemas, auditoriums, showtimes);
	}

	@Bean
	ShowtimeService showtimeService(MovieService movies, AuditoriumService auditoriums, ShowtimeRepository showtimes,
		SeatOccupancyReader occupancy) {
		return new ShowtimeService(movies, auditoriums, showtimes, occupancy);
	}

	@Bean
	PaymentProcessor paymentProcessor(PaymentGateway gateway, PaymentTransactionRepository transactions) {
		return new PaymentProcessor(gateway, transactions);
	}

    @Bean
    BookingService bookingService(ShowtimeService showtimes, BookingRepository bookings, AccountRepository accounts,
                HoldRateLimiter holdRateLimiter, PaymentProcessor paymentProcessor) {
        return new BookingService(showtimes, bookings, accounts, holdRateLimiter, paymentProcessor);
        }

	/** Seeds the initial Admin if ADMIN_PASSWORD is set, or verifies an active Admin already exists. */
	@Bean
	ApplicationRunner adminBootstrap(AccountService accounts, @Value("${app.admin.email}") String email,
		@Value("${app.admin.password:}") String password) {
		return args -> accounts.bootstrapAdmin(email, password);
	}
}
