package vn.edu.uet.cinema.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.edu.uet.cinema.business.auditorium.Auditorium;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;

@SpringBootTest
@AutoConfigureMockMvc
class SeatContentionIntegrationTest {

	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

	static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
		.withExposedPorts(6379);

	static {
		POSTGRES.start();
		REDIS.start();
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("app.jwt.secret", () -> "test-secret-key-with-at-least-32-characters-for-hs256");
		registry.add("app.admin.password", () -> "admin-test-password");
		registry.add("REDIS_HOST", REDIS::getHost);
		registry.add("REDIS_PORT", () -> REDIS.getMappedPort(6379));
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private CinemaService cinemas;

	@Autowired
	private AuditoriumService auditoriums;

	@Autowired
	private MovieService movies;

	@Autowired
	private ShowtimeService showtimes;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@Test
	void concurrentBookingsForSameSeatsAllowExactlyOneAndReturn409WithSeatIdsForOthers() throws Exception {
		int threads = 12;
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		UUID seatA = hall.seats().get(0).id();
		UUID seatB = hall.seats().get(1).id();
		Set<String> expectedSeatStrings = Set.of(seatA.toString(), seatB.toString());

		List<String> tokens = new ArrayList<>(threads);
		for (int i = 0; i < threads; i++) {
			tokens.add(registerAndLoginCustomer());
		}

		CountDownLatch ready = new CountDownLatch(threads);
		CountDownLatch start = new CountDownLatch(1);
		List<Callable<BookingAttemptResult>> tasks = new ArrayList<>(threads);

		for (int i = 0; i < threads; i++) {
			String token = tokens.get(i);
			String body = i % 2 == 0
				? bookingJson(showtimeId, seatA, seatB)
				: bookingJson(showtimeId, seatB, seatA);
			tasks.add(() -> {
				ready.countDown();
				start.await();
				MvcResult result = mockMvc.perform(post("/api/bookings")
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
					.andReturn();
				return new BookingAttemptResult(
					result.getResponse().getStatus(),
					result.getResponse().getContentType(),
					result.getResponse().getContentAsString());
			});
		}

		ExecutorService pool = Executors.newFixedThreadPool(threads);
		List<BookingAttemptResult> results = new ArrayList<>(threads);
		try {
			List<Future<BookingAttemptResult>> futures = tasks.stream().map(pool::submit).toList();
			ready.await();
			start.countDown();
			for (Future<BookingAttemptResult> future : futures) {
				results.add(future.get());
			}
		} finally {
			pool.shutdownNow();
		}

		long createdCount = results.stream().filter(r -> r.status() == 201).count();
		long conflictCount = results.stream().filter(r -> r.status() == 409).count();
		long serverErrorCount = results.stream().filter(r -> r.status() >= 500).count();

		assertThat(createdCount).isEqualTo(1);
		assertThat(conflictCount).isEqualTo(threads - 1);
		assertThat(serverErrorCount).isZero();

		for (BookingAttemptResult result : results) {
			if (result.status() == 409) {
				assertThat(result.contentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
				Map<String, Object> problem = JsonPath.read(result.body(), "$");
				assertThat(problem.get("status")).isEqualTo(409);
				List<String> conflictedSeats = JsonPath.read(result.body(), "$.seatIds");
				assertThat(conflictedSeats).isNotEmpty();
				assertThat(expectedSeatStrings).containsAll(conflictedSeats);
			}
		}

		mockMvc.perform(get("/api/showtimes/" + showtimeId + "/seats"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].status").value("HELD"))
			.andExpect(jsonPath("$[1].status").value("HELD"))
			.andExpect(jsonPath("$[2].status").value("AVAILABLE"));

		assertThat(redisTemplate.keys("lock:seat:" + showtimeId + ":*")).isEmpty();
	}

	@Test
	void redisLockBlocksConcurrentCallerWithoutDeletingForeignLockAndReleasesOwnLocks() throws Exception {
		Auditorium hall = auditorium();
		UUID showtimeId = showtime(hall);
		UUID seatA = hall.seats().get(0).id();
		UUID seatB = hall.seats().get(1).id();
		String foreignKey = "lock:seat:" + showtimeId + ":" + seatA;
		String foreignToken = "foreign-owner-" + UUID.randomUUID();
		redisTemplate.opsForValue().set(foreignKey, foreignToken, Duration.ofSeconds(10));

		try {
			String token = registerAndLoginCustomer();
			MvcResult conflict = mockMvc.perform(post("/api/bookings")
					.header("Authorization", "Bearer " + token)
					.contentType(MediaType.APPLICATION_JSON)
					.content(bookingJson(showtimeId, seatB, seatA)))
				.andExpect(status().isConflict())
				.andReturn();

			List<String> seatIds = JsonPath.read(conflict.getResponse().getContentAsString(), "$.seatIds");
			assertThat(seatIds).containsExactly(seatA.toString());
			// Lua unlock must not delete another owner's lock, and our own lock on seatB must be cleaned up.
			assertThat(redisTemplate.opsForValue().get(foreignKey)).isEqualTo(foreignToken);
			assertThat(redisTemplate.hasKey("lock:seat:" + showtimeId + ":" + seatB)).isFalse();
		} finally {
			redisTemplate.delete(foreignKey);
		}

		// Once the foreign lock is gone, booking succeeds and releases locks cleanly.
		String winnerToken = registerAndLoginCustomer();
		String bookingId = JsonPath.read(mockMvc.perform(post("/api/bookings")
				.header("Authorization", "Bearer " + winnerToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(bookingJson(showtimeId, seatA, seatB)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString(), "$.id");

		mockMvc.perform(delete("/api/bookings/" + bookingId)
				.header("Authorization", "Bearer " + winnerToken))
			.andExpect(status().isNoContent());

		mockMvc.perform(post("/api/bookings")
				.header("Authorization", "Bearer " + registerAndLoginCustomer())
				.contentType(MediaType.APPLICATION_JSON)
				.content(bookingJson(showtimeId, seatA, seatB)))
			.andExpect(status().isCreated());
	}

	private Auditorium auditorium() {
		UUID cinemaId = cinemas.create("Contention Cinema " + UUID.randomUUID(), "Address").id();
		return auditoriums.create(cinemaId, "Hall", 2, 2, List.of(), List.of());
	}

	private UUID showtime(Auditorium hall) {
		UUID movieId = movies.create("Film " + UUID.randomUUID(), "Synopsis", 90, "Drama", AgeRating.P,
			LocalDate.parse("2026-09-01"), "poster").id();
		return showtimes.create(movieId, hall.id(), Instant.now().plus(1, ChronoUnit.DAYS), 100_000).id();
	}

    private String registerAndLoginCustomer() throws Exception {
        String email = "contention-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"Tester\"}".formatted(email)))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.accessToken");
        String verificationBody = mockMvc.perform(post("/api/me/verification")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String verificationToken = JsonPath.read(verificationBody, "$.verificationToken");
        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\"}".formatted(verificationToken)))
                .andExpect(status().isOk());
        return token;
    }

	private static String bookingJson(UUID showtimeId, UUID... seatIds) {
		String seats = String.join(",", Arrays.stream(seatIds).map(id -> "\"" + id + "\"").toList());
		return "{\"showtimeId\":\"%s\",\"seatIds\":[%s]}".formatted(showtimeId, seats);
	}

	private record BookingAttemptResult(int status, String contentType, String body) {
	}
}
