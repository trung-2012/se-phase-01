// Phase 2 comprehensive k6 suite:
// Exercises every Phase 2 improvement in one configurable script:
//   1. browse_and_paginate : Caffeine seat-layout cache + GET /api/movies pagination headers
//   2. book_and_payment    : Rotating verified customers (respects 3 holds/15m), SandboxPaymentGateway
//                            declined-card (402 -> retry 200) and Idempotency-Key duplicate retry
//   3. seat_contention     : Concurrent race on 10 hot seats (Redis distributed lock + DB UNIQUE -> 201/409)
//   4. seat_hoarding_guard : Verifies 4th hold within 15 min by same customer returns HTTP 429
//   5. token_revocation    : Verifies POST /api/auth/logout revokes JWT (next GET /api/me returns 401)
//
// Usage (run from repository root after login.js writes loadtest/results/tokens.json):
//   k6 run -e BASE_URL=http://127.0.0.1:8088 loadtest/k6/phase2-suite.js
//   Optional env vars:
//     TOKENS_FILE=<absolute path>                           (default: loadtest/results/tokens.json)
//     MODE=all|browse|book|contention|hoarding|revocation   (default: all)
//     BROWSE_RATE=50        BROWSE_DURATION=20s
//     BOOK_RATE=20          BOOK_DURATION=20s     SLOT_OFFSET=0
//     CONTENTION_RATE=100   CONTENTION_DURATION=20s   STEP=0
//     HOARDING_VUS=5        REVOCATION_VUS=5
//     RESULTS_DIR=loadtest/results

import http from 'k6/http';
import exec from 'k6/execution';
import { check, fail } from 'k6';
import { Counter, Trend } from 'k6/metrics';
import { textSummary } from 'https://jslib.k6.io/k6-summary/0.1.0/index.js';
import { savedTokens } from './lib/customers.js';
import { SEATS_PER_SHOWTIME, slotAt } from './lib/seat-allocation.js';
import { RESERVED_SHOWTIMES, STEP_SHOWTIMES, seededShowtimes } from './lib/showtimes.js';
import { classifyConflict, validBooking } from './lib/conflicts.js';

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8088';
const MODE = (__ENV.MODE || 'all').toLowerCase();
const RESULTS_DIR = __ENV.RESULTS_DIR || 'loadtest/results';
const SLOT_OFFSET = Number(__ENV.SLOT_OFFSET || 0);
const STEP = Number(__ENV.STEP || 0);

const BROWSE_RATE = Number(__ENV.BROWSE_RATE || 50);
const BROWSE_DURATION = __ENV.BROWSE_DURATION || '20s';
const BOOK_RATE = Number(__ENV.BOOK_RATE || 20);
const BOOK_DURATION = __ENV.BOOK_DURATION || '20s';
const CONTENTION_RATE = Number(__ENV.CONTENTION_RATE || 100);
const CONTENTION_DURATION = __ENV.CONTENTION_DURATION || '20s';
const HOARDING_VUS = Number(__ENV.HOARDING_VUS || 5);
const REVOCATION_VUS = Number(__ENV.REVOCATION_VUS || 5);

const JSON_HEADERS = { 'Content-Type': 'application/json' };
const EXPECTED_HOLD = http.expectedStatuses(201, 409);
const EXPECTED_DECLINE = http.expectedStatuses(402);
const EXPECTED_HOARD_429 = http.expectedStatuses(429);
const EXPECTED_REVOKED_401 = http.expectedStatuses(401);

const tokens = MODE === 'browse' ? [] : savedTokens();

// Custom Phase 2 metrics
const bookingsConfirmed = new Counter('p2_bookings_confirmed');
const paymentsDeclined402 = new Counter('p2_payments_declined_402');
const paymentsIdempotentRetries = new Counter('p2_payments_idempotent_retries');
const contentionWins201 = new Counter('p2_contention_wins_201');
const contentionConflicts409 = new Counter('p2_contention_conflicts_409');
const hoardingBlocked429 = new Counter('p2_hoarding_blocked_429');
const revokedRejected401 = new Counter('p2_revoked_rejected_401');
const upstreamResponses = new Counter('p2_nginx_upstream_seen');
const seatMapDuration = new Trend('p2_seat_map_duration_ms', true);
const moviesPageDuration = new Trend('p2_movies_page_duration_ms', true);
const paymentDuration = new Trend('p2_payment_duration_ms', true);

function buildScenarios() {
	const enabled = (name) => MODE === 'all' || MODE === name;
	const scenarios = {};

	if (enabled('browse')) {
		scenarios.browse_and_paginate = {
			executor: 'constant-arrival-rate',
			exec: 'browseAndPaginate',
			rate: BROWSE_RATE,
			timeUnit: '1s',
			duration: BROWSE_DURATION,
			preAllocatedVUs: Math.min(200, Math.max(20, BROWSE_RATE)),
			maxVUs: 400,
			tags: { scenario: 'browse_and_paginate' },
		};
	}

	if (enabled('book')) {
		scenarios.book_and_payment = {
			executor: 'constant-arrival-rate',
			exec: 'bookAndPayment',
			rate: BOOK_RATE,
			timeUnit: '1s',
			duration: BOOK_DURATION,
			preAllocatedVUs: Math.min(200, Math.max(20, BOOK_RATE)),
			maxVUs: 400,
			tags: { scenario: 'book_and_payment' },
		};
	}

	if (enabled('contention')) {
		scenarios.seat_contention = {
			executor: 'constant-arrival-rate',
			exec: 'seatContention',
			rate: CONTENTION_RATE,
			timeUnit: '1s',
			duration: CONTENTION_DURATION,
			preAllocatedVUs: Math.min(250, Math.max(30, CONTENTION_RATE)),
			maxVUs: 500,
			tags: { scenario: 'seat_contention' },
		};
	}

	if (enabled('hoarding')) {
		scenarios.seat_hoarding_guard = {
			executor: 'per-vu-iterations',
			exec: 'seatHoardingGuard',
			vus: HOARDING_VUS,
			iterations: 1,
			maxDuration: '30s',
			tags: { scenario: 'seat_hoarding_guard' },
		};
	}

	if (enabled('revocation')) {
		scenarios.token_revocation = {
			executor: 'per-vu-iterations',
			exec: 'tokenRevocation',
			vus: REVOCATION_VUS,
			iterations: 1,
			maxDuration: '30s',
			tags: { scenario: 'token_revocation' },
		};
	}

	if (Object.keys(scenarios).length === 0) {
		throw new Error(`Unknown MODE="${MODE}". Use all|browse|book|contention|hoarding|revocation.`);
	}
	return scenarios;
}

export const options = {
	summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
	scenarios: buildScenarios(),
	thresholds: {
		checks: ['rate>=0.99'],
		'http_req_failed{phase:load}': ['rate<=0.01'],
		'http_req_duration{phase:load}': ['p(95)<=300'],
	},
};

function todayVn() {
	return new Date(Date.now() + 7 * 3600 * 1000).toISOString().slice(0, 10);
}

function tomorrowVn() {
	return new Date(Date.now() + (7 + 24) * 3600 * 1000).toISOString().slice(0, 10);
}

function getHeader(res, name) {
	if (res.headers[name] !== undefined) return res.headers[name];
	const lower = name.toLowerCase();
	if (res.headers[lower] !== undefined) return res.headers[lower];
	for (const key of Object.keys(res.headers)) {
		if (key.toLowerCase() === lower) return res.headers[key];
	}
	return undefined;
}

function recordUpstream(res) {
	const upstream = getHeader(res, 'X-Upstream-Addr');
	if (upstream) {
		upstreamResponses.add(1, { upstream });
	}
}

export function setup() {
	const needTokens = MODE !== 'browse';
	const minTokens = HOARDING_VUS + REVOCATION_VUS + 40;
	if (needTokens && tokens.length < minTokens) {
		fail(`Need at least ${minTokens} tokens in TOKENS_FILE (got ${tokens.length}). Run login.js with COUNT=600 or higher.`);
	}

	// Disjoint token slices so scenarios never interfere on Pending holds or revocations.
	const revEnd = tokens.length;
	const revStart = Math.max(0, revEnd - REVOCATION_VUS);
	const hoardStart = Math.max(0, revStart - HOARDING_VUS);
	const usable = hoardStart;
	const bookEnd = Math.floor(usable * 0.65);

	const slices = {
		bookStart: 0,
		bookCount: Math.max(1, bookEnd),
		contentionStart: bookEnd,
		contentionCount: Math.max(1, usable - bookEnd),
		hoardingStart: hoardStart,
		revocationStart: revStart,
	};

	const allShowtimes = seededShowtimes();
	if (allShowtimes.length <= RESERVED_SHOWTIMES) {
		fail(`Not enough seeded showtimes (${allShowtimes.length}); run loadtest/seed.sql first.`);
	}

	// Pick date with showtimes for browse scenario
	let browseDate = tomorrowVn();
	for (const d of [todayVn(), tomorrowVn()]) {
		const r = http.get(`${BASE_URL}/api/showtimes?date=${d}`);
		if (r.status === 200 && r.json().length > 0) {
			browseDate = d;
			break;
		}
	}

	// Load seat maps once per auditorium
	const bookShowtimes = allShowtimes.slice(RESERVED_SHOWTIMES)
		.map((s) => ({ id: s.id, auditoriumId: s.auditoriumId }));
	const uniqueAuds = [...new Map(bookShowtimes.map((s) => [s.auditoriumId, s])).values()];
	const seatResponses = http.batch(uniqueAuds.map((s) => ['GET', `${BASE_URL}/api/showtimes/${s.id}/seats`]));
	const seatsByAuditorium = {};
	seatResponses.forEach((res, i) => {
		if (res.status !== 200) fail(`Setup GET seats failed: HTTP ${res.status}`);
		seatsByAuditorium[uniqueAuds[i].auditoriumId] = res.json().map((seat) => seat.id);
	});

	// Dedicated showtime & 10 hot seats for contention scenario
	const contentionShowtime = allShowtimes[STEP % STEP_SHOWTIMES];
	const hotSeats = seatsByAuditorium[contentionShowtime.auditoriumId].slice(0, 10);

	// Dedicated showtime for seat_hoarding_guard (uses reserved block 20..39)
	const hoardingShowtime = allShowtimes[STEP_SHOWTIMES + (STEP % STEP_SHOWTIMES)];
	const hoardingSeats = seatsByAuditorium[hoardingShowtime.auditoriumId];

	return {
		slices,
		browseDate,
		bookShowtimes,
		seatsByAuditorium,
		contentionShowtimeId: contentionShowtime.id,
		hotSeats,
		hoardingShowtimeId: hoardingShowtime.id,
		hoardingSeats,
	};
}

// 1. Browse + Caffeine seat-layout cache + Movie pagination headers
export function browseAndPaginate({ browseDate }) {
	const page = exec.scenario.iterationInTest % 5;
	const moviesRes = http.get(`${BASE_URL}/api/movies?page=${page}&size=10`, { tags: { phase: 'load', op: 'movies_page' } });
	recordUpstream(moviesRes);
	moviesPageDuration.add(moviesRes.timings.duration);
	check(moviesRes, {
		'movies pagination 200': (r) => r.status === 200,
		'movies pagination headers present': (r) =>
			getHeader(r, 'X-Total-Count') !== undefined
			&& getHeader(r, 'X-Total-Pages') !== undefined
			&& getHeader(r, 'X-Page') === String(page)
			&& getHeader(r, 'X-Page-Size') === '10',
	});

	const listRes = http.get(`${BASE_URL}/api/showtimes?date=${browseDate}`, { tags: { phase: 'load', op: 'showtimes_list' } });
	recordUpstream(listRes);
	if (!check(listRes, { 'showtimes list 200': (r) => r.status === 200 })) {
		return;
	}
	const showtimes = listRes.json();
	const picked = showtimes[(__VU + __ITER) % showtimes.length];
	const seatRes = http.get(`${BASE_URL}/api/showtimes/${picked.id}/seats`, { tags: { phase: 'load', op: 'seat_map' } });
	recordUpstream(seatRes);
	seatMapDuration.add(seatRes.timings.duration);
	check(seatRes, {
		'seat map 200': (r) => r.status === 200,
		'seat map has 120 seats': (r) => r.status === 200 && r.json().length === SEATS_PER_SHOWTIME,
	});
}

// 2. Book + SandboxPaymentGateway (declined 402 + Idempotency-Key retries + confirmed 200)
export function bookAndPayment({ slices, bookShowtimes, seatsByAuditorium }) {
	const iter = exec.scenario.iterationInTest;
	// Rotate across verified customers so each customer stays <= 3 holds per 15 min.
	const tokenIdx = slices.bookStart + (iter % slices.bookCount);
	const token = tokens[tokenIdx];
	const slot = slotAt(SLOT_OFFSET + iter, bookShowtimes, seatsByAuditorium);
	if (!slot) {
		fail('Ran out of seeded seats for book_and_payment');
	}
	const { showtimeId, seatId } = slot;
	const authHeaders = { ...JSON_HEADERS, Authorization: `Bearer ${token}` };

	const holdRes = http.post(
		`${BASE_URL}/api/bookings`,
		JSON.stringify({ showtimeId, seatIds: [seatId] }),
		{ tags: { phase: 'load', op: 'book_hold' }, headers: authHeaders },
	);
	recordUpstream(holdRes);
	const held = check(holdRes, {
		'book hold returns 201 PENDING': (r) => validBooking(r, 201, 'PENDING', showtimeId, seatId),
	});
	if (!held) {
		return;
	}
	const bookingId = holdRes.json('id');

	// 20% of bookings exercise declined card (402) before paying with valid card
	if (iter % 5 === 0) {
		const declineRes = http.post(
			`${BASE_URL}/api/bookings/${bookingId}/payment`,
			JSON.stringify({ paymentMethodToken: 'tok_decline' }),
			{
				tags: { phase: 'load', op: 'pay_decline' },
				headers: { ...authHeaders, 'Idempotency-Key': `k6-dec-${bookingId}` },
				responseCallback: EXPECTED_DECLINE,
			},
		);
		recordUpstream(declineRes);
		if (check(declineRes, { 'declined card returns 402': (r) => r.status === 402 })) {
			paymentsDeclined402.add(1);
		}
	}

	const idemKey = `k6-pay-${bookingId}`;
	const payRes = http.post(
		`${BASE_URL}/api/bookings/${bookingId}/payment`,
		JSON.stringify({ paymentMethodToken: 'tok_visa' }),
		{
			tags: { phase: 'load', op: 'pay_charge' },
			headers: { ...authHeaders, 'Idempotency-Key': idemKey },
		},
	);
	recordUpstream(payRes);
	paymentDuration.add(payRes.timings.duration);
	if (check(payRes, { 'payment confirms booking (200)': (r) => validBooking(r, 200, 'CONFIRMED', showtimeId, seatId, bookingId) })) {
		bookingsConfirmed.add(1);
	}

	// 20% of bookings exercise idempotent retry with the same Idempotency-Key
	if (iter % 5 === 1) {
		const retryRes = http.post(
			`${BASE_URL}/api/bookings/${bookingId}/payment`,
			JSON.stringify({ paymentMethodToken: 'tok_visa' }),
			{
				tags: { phase: 'load', op: 'pay_idempotent_retry' },
				headers: { ...authHeaders, 'Idempotency-Key': idemKey },
			},
		);
		recordUpstream(retryRes);
		if (check(retryRes, { 'idempotent retry returns same 200 CONFIRMED': (r) => validBooking(r, 200, 'CONFIRMED', showtimeId, seatId, bookingId) })) {
			paymentsIdempotentRetries.add(1);
		}
	}
}

// 3. Concurrent seat contention on 10 hot seats (Redis distributed lock + DB unique index)
export function seatContention({ slices, contentionShowtimeId, hotSeats }) {
	const iter = exec.scenario.iterationInTest;
	const token = tokens[slices.contentionStart + (iter % slices.contentionCount)];
	const seatId = hotSeats[iter % hotSeats.length];

	const res = http.post(
		`${BASE_URL}/api/bookings`,
		JSON.stringify({ showtimeId: contentionShowtimeId, seatIds: [seatId] }),
		{
			tags: { phase: 'load', op: 'contention_hold' },
			headers: { ...JSON_HEADERS, Authorization: `Bearer ${token}` },
			responseCallback: EXPECTED_HOLD,
		},
	);
	recordUpstream(res);

	if (res.status === 201) {
		contentionWins201.add(1);
		check(res, { 'contention winner gets valid 201': (r) => validBooking(r, 201, 'PENDING', contentionShowtimeId, seatId) });
	} else if (res.status === 409) {
		contentionConflicts409.add(1);
		const kind = classifyConflict(res, seatId);
		check(res, { 'contention loser gets valid 409 conflict': () => kind !== null });
	} else {
		check(res, { 'contention status is 201 or 409': () => false });
	}
}

// 4. Seat hoarding protection: 3 holds succeed (and abandoned), 4th hold within 15m -> 429
export function seatHoardingGuard({ slices, hoardingShowtimeId, hoardingSeats }) {
	const vuIndex = exec.vu.idInScenario - 1;
	const token = tokens[slices.hoardingStart + vuIndex];
	const headers = { ...JSON_HEADERS, Authorization: `Bearer ${token}` };

	for (let attempt = 0; attempt < 3; attempt++) {
		const seatId = hoardingSeats[(vuIndex * 4 + attempt) % hoardingSeats.length];
		const hold = http.post(
			`${BASE_URL}/api/bookings`,
			JSON.stringify({ showtimeId: hoardingShowtimeId, seatIds: [seatId] }),
			{ tags: { phase: 'load', op: 'hoarding_hold_allowed' }, headers },
		);
		recordUpstream(hold);
		const ok = check(hold, { 'hoarding attempts 1..3 succeed (201)': (r) => r.status === 201 });
		if (ok) {
			const id = hold.json('id');
			const del = http.del(`${BASE_URL}/api/bookings/${id}`, null, {
				tags: { phase: 'load', op: 'hoarding_abandon' },
				headers: { Authorization: headers.Authorization },
			});
			recordUpstream(del);
			check(del, { 'hoarding abandon returns 204': (r) => r.status === 204 });
		}
	}

	// 4th attempt within 15 minutes must be rejected with 429
	const fourthSeatId = hoardingSeats[(vuIndex * 4 + 3) % hoardingSeats.length];
	const blocked = http.post(
		`${BASE_URL}/api/bookings`,
		JSON.stringify({ showtimeId: hoardingShowtimeId, seatIds: [fourthSeatId] }),
		{
			tags: { phase: 'load', op: 'hoarding_hold_blocked' },
			headers,
			responseCallback: EXPECTED_HOARD_429,
		},
	);
	recordUpstream(blocked);
	if (check(blocked, { '4th hold in 15m rejected with 429': (r) => r.status === 429 })) {
		hoardingBlocked429.add(1);
	}
}

// 5. JWT token revocation via POST /api/auth/logout (Redis blacklist)
export function tokenRevocation({ slices }) {
	const vuIndex = exec.vu.idInScenario - 1;
	const token = tokens[slices.revocationStart + vuIndex];
	const auth = { Authorization: `Bearer ${token}` };

	const before = http.get(`${BASE_URL}/api/me`, { tags: { phase: 'load', op: 'me_before_logout' }, headers: auth });
	recordUpstream(before);
	check(before, { 'GET /api/me valid before logout (200)': (r) => r.status === 200 });

	const logout = http.post(`${BASE_URL}/api/auth/logout`, null, { tags: { phase: 'load', op: 'logout' }, headers: auth });
	recordUpstream(logout);
	check(logout, { 'POST /api/auth/logout returns 204': (r) => r.status === 204 });

	const after = http.get(`${BASE_URL}/api/me`, {
		tags: { phase: 'load', op: 'me_after_logout' },
		headers: auth,
		responseCallback: EXPECTED_REVOKED_401,
	});
	recordUpstream(after);
	if (check(after, { 'revoked token rejected with 401': (r) => r.status === 401 })) {
		revokedRejected401.add(1);
	}
}

export function handleSummary(data) {
	delete data.setup_data;
	return {
		stdout: textSummary(data, { indent: ' ', enableColors: false }),
		[`${RESULTS_DIR}/phase2-summary.json`]: JSON.stringify(data, null, 2),
	};
}
