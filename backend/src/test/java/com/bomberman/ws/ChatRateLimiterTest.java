package com.bomberman.ws;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChatRateLimiterTest {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-01T18:00:00Z"));
	private final ChatRateLimiter limiter = new ChatRateLimiter(clock);

	@Test
	void allowsFiveMessagesPerFiveSeconds() {
		UUID player = UUID.randomUUID();
		for (int i = 0; i < 5; i++) {
			assertThat(limiter.allow(player)).isTrue();
		}

		assertThat(limiter.allow(player)).isFalse();

		clock.advance(Duration.ofSeconds(5));
		assertThat(limiter.allow(player)).isTrue();
	}

	@Test
	void limitsEachPlayerIndependently() {
		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		for (int i = 0; i < 6; i++) {
			limiter.allow(first);
		}

		assertThat(limiter.allow(second)).isTrue();
	}

	@Test
	void forgettingAPlayerClearsTheirWindow() {
		UUID player = UUID.randomUUID();
		for (int i = 0; i < 5; i++) {
			limiter.allow(player);
		}
		limiter.forget(player);

		assertThat(limiter.allow(player)).isTrue();
	}

	private static final class MutableClock extends Clock {

		private Instant instant;

		private MutableClock(Instant instant) {
			this.instant = instant;
		}

		void advance(Duration duration) {
			instant = instant.plus(duration);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return instant;
		}

	}

}
