package com.bomberman.session;

import com.bomberman.persistence.entity.PlayerEntity;
import com.bomberman.persistence.repository.PlayerRepository;
import com.bomberman.session.dto.SessionResponse;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SessionTtlTest {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-01T18:00:00Z"));
	private final PlayerRepository players = mock(PlayerRepository.class);
	private final SessionService service = new SessionService(players, clock);

	@Test
	void aSessionExpiresAfterThirtyMinutes() {
		PlayerEntity saved = mock(PlayerEntity.class);
		when(saved.getId()).thenReturn(UUID.randomUUID());
		when(players.save(any(PlayerEntity.class))).thenReturn(saved);
		SessionResponse response = service.create("Ada");

		clock.advance(Duration.ofMinutes(29));
		assertThat(service.find(response.sessionId())).isPresent();

		clock.advance(Duration.ofMinutes(2));
		assertThat(service.find(response.sessionId())).isEmpty();
		assertThat(service.activeSessionCount()).isZero();
	}

	@Test
	void pruneDropsOnlyExpiredSessions() {
		PlayerEntity saved = mock(PlayerEntity.class);
		when(saved.getId()).thenReturn(UUID.randomUUID());
		when(players.save(any(PlayerEntity.class))).thenReturn(saved);
		SessionResponse oldSession = service.create("Old");
		clock.advance(Duration.ofMinutes(31));
		SessionResponse fresh = service.create("Fresh");

		service.pruneExpired();

		assertThat(service.find(oldSession.sessionId())).isEmpty();
		assertThat(service.find(fresh.sessionId())).isPresent();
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
