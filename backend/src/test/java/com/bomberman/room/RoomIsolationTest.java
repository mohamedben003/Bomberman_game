package com.bomberman.room;

import com.bomberman.game.model.Direction;
import com.bomberman.room.dto.SnapshotPayload;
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

class RoomIsolationTest {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-01T18:00:00Z"));
	private final RecordingPublisher events = new RecordingPublisher();
	private final RoomService rooms = new RoomService(new RoomManager(), clock, events);

	@Test
	void twoMatchesTickIndependentlyWithoutCrossTalk() {
		RoomSnapshot first = startFourPlayerMatch();
		RoomSnapshot second = startFourPlayerMatch();
		assertThat(first.id()).isNotEqualTo(second.id());
		events.clear();

		for (int i = 0; i < 5; i++) {
			rooms.tickMatch(first.id());
		}

		List<SnapshotEvent> snapshots = events.ofType(SnapshotEvent.class);
		assertThat(snapshots).isNotEmpty();
		assertThat(snapshots).allMatch(event -> event.roomId().equals(first.id()));
		assertThat(events.ofType(SnapshotEvent.class))
			.extracting(SnapshotEvent::snapshot)
			.extracting(SnapshotPayload::tick)
			.contains(5);
	}

	@Test
	void aForgedPlayerIdCannotActInARoom() {
		RoomSnapshot room = startFourPlayerMatch();

		assertThat(rooms.act(room.id(), UUID.randomUUID(), MatchAction.Kind.PLACE_BOMB, null))
			.isEqualTo(ActionStatus.INVALID);
	}

	@Test
	void eliminatedAndDisconnectedPlayersCannotAct() {
		RoomSnapshot room = startFourPlayerMatch();
		UUID fourth = room.members().get(3).playerId();
		UUID third = room.members().get(2).playerId();
		UUID second = room.members().get(1).playerId();

		rooms.leave(room.id(), fourth);
		assertThat(rooms.act(room.id(), fourth, MatchAction.Kind.MOVE, Direction.LEFT))
			.isEqualTo(ActionStatus.NOT_ALIVE);

		rooms.leave(room.id(), third);
		rooms.leave(room.id(), second);
		assertThat(rooms.act(room.id(), second, MatchAction.Kind.PLACE_BOMB, null))
			.isEqualTo(ActionStatus.MATCH_FINISHED);
	}

	@Test
	void aFinishedRoomIsReleasedAfterTheLastClientLeaves() {
		RoomSnapshot room = startFourPlayerMatch();
		rooms.leave(room.id(), room.members().get(3).playerId());
		rooms.leave(room.id(), room.members().get(2).playerId());
		rooms.leave(room.id(), room.members().get(1).playerId());
		assertThat(rooms.snapshot(room.id()).orElseThrow().phase()).isEqualTo(RoomPhase.FINISHED);

		rooms.leave(room.id(), room.members().getFirst().playerId());

		assertThat(rooms.snapshot(room.id())).isEmpty();
		assertThat(rooms.roomCount()).isZero();
	}

	private RoomSnapshot startFourPlayerMatch() {
		for (int i = 0; i < 4; i++) {
			rooms.join(guest("P" + UUID.randomUUID().toString().substring(0, 8)));
		}
		RoomSnapshot last = rooms.snapshots().getLast();
		clock.advance(Duration.ofSeconds(20));
		rooms.lobbyTick();
		return rooms.snapshot(last.id()).orElseThrow();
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

		void clear() {
			events.clear();
		}

	}

}
