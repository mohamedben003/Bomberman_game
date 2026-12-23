package com.bomberman.room;

import com.bomberman.room.dto.MatchStartPayload;
import com.bomberman.room.event.MatchStartEvent;
import com.bomberman.room.event.RoomStateEvent;
import com.bomberman.session.GuestSession;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEvent;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RoomServiceTest {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-01T18:00:00Z"));
	private final RecordingPublisher events = new RecordingPublisher();
	private final RoomManager manager = new RoomManager();
	private final RoomService rooms = new RoomService(manager, clock, events);

	@Test
	void theFirstPlayerStartsTheTwentySecondWaitingTimer() {
		RoomSnapshot room = rooms.join(guest("Ada"));

		assertThat(room.phase()).isEqualTo(RoomPhase.WAITING);
		assertThat(room.timer().kind()).isEqualTo(TimerKind.WAITING);
		assertThat(room.timer().secondsLeft(clock.instant())).isEqualTo(20);
		assertThat(room.members()).extracting(RoomSnapshot.Member::nickname).containsExactly("Ada");
	}

	@Test
	void theFourthPlayerStartsTheCountdownImmediately() {
		rooms.join(guest("A"));
		rooms.join(guest("B"));
		rooms.join(guest("C"));
		clock.advance(Duration.ofSeconds(5));
		RoomSnapshot room = rooms.join(guest("D"));

		assertThat(room.phase()).isEqualTo(RoomPhase.COUNTDOWN);
		assertThat(room.timer().kind()).isEqualTo(TimerKind.COUNTDOWN);
		assertThat(room.timer().secondsLeft(clock.instant())).isEqualTo(10);
	}

	@Test
	void theWaitingTimerExpiryStartsTheCountdownWithTwoPlayers() {
		rooms.join(guest("A"));
		rooms.join(guest("B"));
		clock.advance(Duration.ofSeconds(20));

		rooms.lobbyTick();

		RoomSnapshot room = rooms.snapshot(rooms.snapshots().getFirst().id()).orElseThrow();
		assertThat(room.phase()).isEqualTo(RoomPhase.COUNTDOWN);
		assertThat(room.timer().secondsLeft(clock.instant())).isEqualTo(10);
	}

	@Test
	void theWaitingTimerExpiryStartsTheCountdownWithThreePlayers() {
		rooms.join(guest("A"));
		rooms.join(guest("B"));
		rooms.join(guest("C"));
		clock.advance(Duration.ofSeconds(20));

		rooms.lobbyTick();

		assertThat(rooms.snapshots().getFirst().phase()).isEqualTo(RoomPhase.COUNTDOWN);
		assertThat(rooms.snapshots().getFirst().count()).isEqualTo(3);
	}

	@Test
	void aDepartureLeavingOnePlayerKeepsWaiting() {
		rooms.join(guest("A"));
		GuestSession bob = guest("B");
		RoomSnapshot room = rooms.join(bob);

		rooms.leave(room.id(), bob.playerId());

		RoomSnapshot remaining = rooms.snapshot(room.id()).orElseThrow();
		assertThat(remaining.phase()).isEqualTo(RoomPhase.WAITING);
		assertThat(remaining.count()).isOne();
	}

	@Test
	void onePlayerKeepsWaitingAndTheNextJoinStartsTheCountdown() {
		RoomSnapshot first = rooms.join(guest("A"));
		clock.advance(Duration.ofSeconds(25));
		rooms.lobbyTick();

		RoomSnapshot waiting = rooms.snapshot(first.id()).orElseThrow();
		assertThat(waiting.phase()).isEqualTo(RoomPhase.WAITING);
		assertThat(waiting.timer()).isNull();

		RoomSnapshot room = rooms.join(guest("B"));
		assertThat(room.phase()).isEqualTo(RoomPhase.COUNTDOWN);
		assertThat(room.timer().secondsLeft(clock.instant())).isEqualTo(10);
	}

	@Test
	void droppingBelowTwoDuringCountdownCancelsAndReopensAdmission() {
		rooms.join(guest("A"));
		GuestSession bob = guest("B");
		RoomSnapshot room = rooms.join(bob);
		clock.advance(Duration.ofSeconds(20));
		rooms.lobbyTick();
		assertThat(rooms.snapshot(room.id()).orElseThrow().phase()).isEqualTo(RoomPhase.COUNTDOWN);

		rooms.leave(room.id(), bob.playerId());

		RoomSnapshot cancelled = rooms.snapshot(room.id()).orElseThrow();
		assertThat(cancelled.phase()).isEqualTo(RoomPhase.WAITING);
		assertThat(cancelled.timer()).isNull();

		RoomSnapshot reopened = rooms.join(guest("C"));
		assertThat(reopened.phase()).isEqualTo(RoomPhase.COUNTDOWN);
		assertThat(reopened.timer().secondsLeft(clock.instant())).isEqualTo(10);
	}

	@Test
	void countdownContinuesWhenFourPlayersDropToThree() {
		rooms.join(guest("A"));
		rooms.join(guest("B"));
		rooms.join(guest("C"));
		GuestSession dave = guest("D");
		RoomSnapshot room = rooms.join(dave);

		rooms.leave(room.id(), dave.playerId());

		RoomSnapshot remaining = rooms.snapshot(room.id()).orElseThrow();
		assertThat(remaining.phase()).isEqualTo(RoomPhase.COUNTDOWN);
		assertThat(remaining.count()).isEqualTo(3);
	}

	@Test
	void anEmptyRoomIsClosed() {
		GuestSession ada = guest("A");
		RoomSnapshot room = rooms.join(ada);

		rooms.leave(room.id(), ada.playerId());

		assertThat(rooms.roomCount()).isZero();
		assertThat(rooms.snapshot(room.id())).isEmpty();
	}

	@Test
	void admissionDuringCountdownGoesToAnotherRoom() {
		rooms.join(guest("A"));
		rooms.join(guest("B"));
		clock.advance(Duration.ofSeconds(20));
		rooms.lobbyTick();
		RoomSnapshot first = rooms.snapshots().getFirst();
		assertThat(first.phase()).isEqualTo(RoomPhase.COUNTDOWN);

		RoomSnapshot second = rooms.join(guest("C"));

		assertThat(second.id()).isNotEqualTo(first.id());
		assertThat(second.phase()).isEqualTo(RoomPhase.WAITING);
		assertThat(rooms.roomCount()).isEqualTo(2);
	}

	@Test
	void duplicateNicknamesAreCaseInsensitiveAndRejectTheJoinWithoutANewRoom() {
		rooms.join(guest("Ada"));

		assertThatThrownBy(() -> rooms.join(guest("ada")))
			.isInstanceOf(NicknameTakenException.class);
		assertThat(rooms.roomCount()).isOne();
		assertThat(rooms.snapshots().getFirst().count()).isOne();
	}

	@Test
	void everyMembershipChangePublishesARoomStateEvent() {
		rooms.join(guest("A"));
		GuestSession bob = guest("B");
		RoomSnapshot room = rooms.join(bob);
		events.clear();

		rooms.leave(room.id(), bob.playerId());

		assertThat(events.events).anyMatch(RoomStateEvent.class::isInstance);
	}

	@Test
	void soloRoomIsPrivateWithTheHumanAsHostAndOneBot() {
		GuestSession ada = guest("Ada");

		RoomSnapshot room = rooms.joinSolo(ada);

		assertThat(room.locked()).isTrue();
		assertThat(room.phase()).isEqualTo(RoomPhase.WAITING);
		assertThat(room.timer()).isNull();
		assertThat(room.hostPlayerId()).isEqualTo(ada.playerId());
		assertThat(room.members()).extracting(RoomSnapshot.Member::bot).containsExactly(false, true);
		assertThat(room.members().get(1).playerId()).isEqualTo(RoomService.BOT_PLAYER_ID);
	}

	@Test
	void soloRoomStartsAtOnceWithTheHumanInSlotZero() {
		GuestSession ada = guest("Ada");
		RoomSnapshot room = rooms.joinSolo(ada);
		events.clear();

		assertThat(rooms.startNow(room.id(), ada.playerId())).isEqualTo(ActionStatus.OK);

		assertThat(rooms.snapshot(room.id()).orElseThrow().phase()).isEqualTo(RoomPhase.PLAYING);
		assertThat(events.events).anyMatch(MatchStartEvent.class::isInstance);
		MatchStartPayload start = rooms.matchStart(room.id(), ada.playerId()).orElseThrow();
		assertThat(start.players()).extracting(MatchStartPayload.MatchPlayer::slot).containsExactly(0, 1);
	}

	@Test
	void aSoloRoomClosesWhenItsHumanLeaves() {
		GuestSession ada = guest("Ada");
		RoomSnapshot room = rooms.joinSolo(ada);

		rooms.leave(room.id(), ada.playerId());

		assertThat(rooms.roomCount()).isZero();
		assertThat(rooms.snapshot(room.id())).isEmpty();
	}

	@Test
	void aSoloRoomStartsTheNextMatchWithoutWaiting() {
		GuestSession ada = guest("Ada");
		RoomSnapshot room = rooms.joinSolo(ada);
		rooms.startNow(room.id(), ada.playerId());
		manager.get(room.id()).orElseThrow().phase(RoomPhase.FINISHED);
		events.clear();

		assertThat(rooms.backToRoom(room.id(), ada.playerId())).isEqualTo(ActionStatus.OK);

		RoomSnapshot next = rooms.snapshot(room.id()).orElseThrow();
		assertThat(next.phase()).isEqualTo(RoomPhase.PLAYING);
		assertThat(next.members()).extracting(RoomSnapshot.Member::slot).containsExactly(0, 1);
		assertThat(events.events).anyMatch(MatchStartEvent.class::isInstance);
	}

	@Test
	void aSecondBackToRoomKeepsTheWaitingRoomAndItsTimer() {
		GuestSession ada = guest("Ada");
		GuestSession bob = guest("Bob");
		RoomSnapshot room = rooms.join(ada);
		rooms.join(bob);
		manager.get(room.id()).orElseThrow().phase(RoomPhase.FINISHED);
		assertThat(rooms.backToRoom(room.id(), ada.playerId())).isEqualTo(ActionStatus.OK);
		clock.advance(Duration.ofSeconds(5));
		events.clear();

		assertThat(rooms.backToRoom(room.id(), bob.playerId())).isEqualTo(ActionStatus.OK);

		RoomSnapshot after = rooms.snapshot(room.id()).orElseThrow();
		assertThat(after.phase()).isEqualTo(RoomPhase.WAITING);
		assertThat(after.timer().kind()).isEqualTo(TimerKind.WAITING);
		assertThat(after.timer().secondsLeft(clock.instant())).isEqualTo(15);
		assertThat(events.events).anyMatch(RoomStateEvent.class::isInstance);
		assertThat(events.events).noneMatch(MatchStartEvent.class::isInstance);
	}

	@Test
	void aNonMemberCannotSendBackToRoom() {
		RoomSnapshot room = rooms.join(guest("Ada"));
		manager.get(room.id()).orElseThrow().phase(RoomPhase.FINISHED);

		assertThat(rooms.backToRoom(room.id(), UUID.randomUUID())).isEqualTo(ActionStatus.INVALID);
		assertThat(rooms.snapshot(room.id()).orElseThrow().phase()).isEqualTo(RoomPhase.FINISHED);
	}

	@Test
	void botNicknameAvoidsTheHumanNickname() {
		RoomSnapshot room = rooms.joinSolo(guest("Bot"));

		assertThat(room.members()).extracting(RoomSnapshot.Member::nickname)
			.containsExactly("Bot", "Bot 2");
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
		public void publishEvent(ApplicationEvent event) {
			events.add(event);
		}

		@Override
		public void publishEvent(Object event) {
			events.add(event);
		}

		void clear() {
			events.clear();
		}

	}

}
