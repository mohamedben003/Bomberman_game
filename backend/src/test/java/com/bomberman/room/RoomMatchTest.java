package com.bomberman.room;

import com.bomberman.game.GameConstants;
import com.bomberman.game.model.Direction;
import com.bomberman.room.dto.MatchEndPayload;
import com.bomberman.room.dto.MatchStartPayload;
import com.bomberman.room.dto.SnapshotPayload;
import com.bomberman.room.event.MatchEndEvent;
import com.bomberman.room.event.MatchStartEvent;
import com.bomberman.room.event.SnapshotEvent;
import com.bomberman.session.GuestSession;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RoomMatchTest {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-01T18:00:00Z"));
	private final RecordingPublisher events = new RecordingPublisher();
	private final RoomService rooms = new RoomService(new RoomManager(), clock, events);

	@Test
	void countdownEndStartsTheMatchWithSlotsCornersAndATickZeroSnapshot() {
		RoomSnapshot room = startTwoPlayerMatch();

		assertThat(room.phase()).isEqualTo(RoomPhase.PLAYING);
		assertThat(room.members()).extracting(RoomSnapshot.Member::slot).containsExactly(0, 1);
		assertThat(events.ofType(MatchStartEvent.class)).hasSize(1);
		assertThat(events.ofType(SnapshotEvent.class)).size().isGreaterThanOrEqualTo(1);

		UUID firstPlayer = room.members().getFirst().playerId();
		MatchStartPayload start = rooms.matchStart(room.id(), firstPlayer).orElseThrow();
		assertThat(start.tiles()).hasSize(GameConstants.TILE_COUNT);
		assertThat(start.you().slot()).isZero();
		assertThat(start.players()).extracting(MatchStartPayload.MatchPlayer::corner)
			.containsExactly(com.bomberman.game.model.Corner.TOP_LEFT,
					com.bomberman.game.model.Corner.BOTTOM_RIGHT);
		assertThat(start.config().serverTickMs()).isEqualTo(GameConstants.SERVER_TICK_MS);
	}

	@Test
	void actionsAreQueuedAndAppliedOnTheNextTick() {
		RoomSnapshot room = startTwoPlayerMatch();
		UUID firstPlayer = room.members().getFirst().playerId();
		events.clear();

		assertThat(rooms.act(room.id(), firstPlayer, MatchAction.Kind.MOVE, Direction.RIGHT))
			.isEqualTo(ActionStatus.OK);
		for (int i = 0; i < 5; i++) {
			rooms.tickMatch(room.id());
		}

		assertThat(events.ofType(SnapshotEvent.class)).isNotEmpty();
		SnapshotPayload last = events.lastOfType(SnapshotEvent.class).snapshot();
		assertThat(last.players().getFirst().x()).isGreaterThan(1.5);
		assertThat(last.tick()).isEqualTo(5);
	}

	@Test
	void anActionOutsideAPlayingMatchIsRejected() {
		RoomSnapshot waiting = rooms.join(guest("Ada"));

		assertThat(rooms.act(waiting.id(), waiting.members().getFirst().playerId(),
				MatchAction.Kind.PLACE_BOMB, null)).isEqualTo(ActionStatus.NOT_PLAYING);
	}

	@Test
	void aDisconnectForfeitsTheMatchAndSendsMatchEndOnce() {
		RoomSnapshot room = startTwoPlayerMatch();
		UUID secondPlayer = room.members().get(1).playerId();
		events.clear();

		rooms.leave(room.id(), secondPlayer);

		assertThat(events.ofType(MatchEndEvent.class)).hasSize(1);
		MatchEndPayload end = events.lastOfType(MatchEndEvent.class).payload();
		assertThat(end.outcome()).isEqualTo(com.bomberman.game.model.MatchOutcome.WIN);
		assertThat(end.winner()).isNotNull();
		assertThat(end.players())
			.extracting(MatchEndPayload.EndPlayer::result)
			.containsExactlyInAnyOrder(com.bomberman.game.model.PlayerOutcome.WINNER,
					com.bomberman.game.model.PlayerOutcome.DISCONNECTED);
		assertThat(rooms.snapshot(room.id()).orElseThrow().phase()).isEqualTo(RoomPhase.FINISHED);

		rooms.tickMatch(room.id());
		assertThat(events.ofType(MatchEndEvent.class)).hasSize(1);
	}

	private RoomSnapshot startTwoPlayerMatch() {
		rooms.join(guest("Ada"));
		RoomSnapshot room = rooms.join(guest("Bob"));
		clock.advance(Duration.ofSeconds(20));
		rooms.lobbyTick();
		clock.advance(Duration.ofSeconds(10));
		rooms.lobbyTick();
		return rooms.snapshot(room.id()).orElseThrow();
	}

	private static GuestSession guest(String nickname) {
		return new GuestSession(UUID.randomUUID(), UUID.randomUUID(), nickname, Instant.now());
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

	private static final class RecordingPublisher implements ApplicationEventPublisher {

		private final List<Object> events = new ArrayList<>();

		@Override
		public void publishEvent(Object event) {
			events.add(event);
		}

		<T> List<T> ofType(Class<T> type) {
			return events.stream().filter(type::isInstance).map(type::cast).toList();
		}

		<T> T lastOfType(Class<T> type) {
			List<T> matches = ofType(type);
			return matches.getLast();
		}

		void clear() {
			events.clear();
		}

	}

}
