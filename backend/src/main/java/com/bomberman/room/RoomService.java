package com.bomberman.room;

import com.bomberman.game.GameConstants;
import com.bomberman.game.GameEngine;
import com.bomberman.game.model.Corner;
import com.bomberman.game.model.Direction;
import com.bomberman.game.model.MatchResult;
import com.bomberman.game.model.Participant;
import com.bomberman.game.model.PlayerState;
import com.bomberman.room.dto.MatchEndPayload;
import com.bomberman.room.dto.MatchStartPayload;
import com.bomberman.room.dto.SnapshotPayload;
import com.bomberman.room.dto.TilesPayload;
import com.bomberman.room.event.MatchCompletedEvent;
import com.bomberman.room.event.MatchEndEvent;
import com.bomberman.room.event.MatchStartEvent;
import com.bomberman.room.event.RoomStateEvent;
import com.bomberman.room.event.SnapshotEvent;
import com.bomberman.room.event.SystemChatEvent;
import com.bomberman.room.event.TilesEvent;
import com.bomberman.session.GuestSession;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Matchmaking, the room phase machine and live match orchestration. All mutations are serialized
 * per room; outgoing events are published after the lock is released, so no socket or database
 * work happens while holding a room.
 */
@Service
public class RoomService {

	public static final long WAITING_MS = 20_000;
	public static final long COUNTDOWN_MS = 10_000;
	private static final long ROOM_STATE_INTERVAL_MS = 1_000;

	private final RoomManager manager;
	private final Clock clock;
	private final ApplicationEventPublisher events;
	private final Map<UUID, Long> lastStateBroadcast = new ConcurrentHashMap<>();

	public RoomService(RoomManager manager, Clock clock, ApplicationEventPublisher events) {
		this.manager = manager;
		this.clock = clock;
		this.events = events;
	}

	public RoomSnapshot join(GuestSession guest) {
		RoomSnapshot snapshot;
		synchronized (this) {
			Instant now = clock.instant();
			Room room = manager.rooms()
				.stream()
				.filter(candidate -> candidate.phase() == RoomPhase.WAITING && !candidate.isFull())
				.findFirst()
				.orElse(null);
			if (room == null) {
				room = new Room(UUID.randomUUID(), now);
				manager.add(room);
			}
			if (room.hasNickname(guest.nickname())) {
				throw new NicknameTakenException(guest.nickname());
			}
			room.add(guest);
			if (room.size() >= Room.MAX_PLAYERS) {
				startCountdown(room, now);
			}
			else if (room.size() == 1 && room.timer() == null) {
				room.timer(new LobbyTimer(TimerKind.WAITING, now.plusMillis(WAITING_MS)));
			}
			else if (room.size() >= Room.MIN_PLAYERS
					&& (room.timer() == null || room.timer().expired(now))) {
				startCountdown(room, now);
			}
			lastStateBroadcast.put(room.id(), now.toEpochMilli());
			snapshot = room.snapshot();
		}
		return snapshot;
	}

	/**
	 * Removes a player. During the countdown a departure below two players cancels it; during a
	 * match the player forfeits their lives and the winner check runs for everyone else.
	 */
	public Optional<RoomSnapshot> leave(UUID roomId, UUID playerId) {
		RoomSnapshot snapshot;
		String chat;
		SnapshotPayload playingSnapshot = null;
		MatchEndPayload ended = null;
		MatchRecord completed = null;
		synchronized (this) {
			Room room = manager.get(roomId).orElse(null);
			if (room == null) {
				return Optional.empty();
			}
			RoomPhase phaseBefore = room.phase();
			RoomPlayer removed = room.remove(playerId);
			if (removed == null) {
				return Optional.empty();
			}
			if (room.isEmpty()) {
				manager.remove(roomId);
				lastStateBroadcast.remove(roomId);
				return Optional.empty();
			}
			if (phaseBefore == RoomPhase.COUNTDOWN && room.size() < Room.MIN_PLAYERS) {
				cancelCountdown(room);
			}
			if (phaseBefore == RoomPhase.PLAYING) {
				synchronized (room) {
					MatchSession match = room.match();
					if (match != null && !match.finished()) {
						Participant participant = match.participant(playerId);
						if (participant != null) {
							match.engine().forfeit(participant.slot());
							if (match.engine().finished()) {
								match.finish(match.engine().result());
								room.phase(RoomPhase.FINISHED);
								Instant endedAt = clock.instant();
								ended = matchEndPayload(match, endedAt);
								completed = matchRecord(match, endedAt);
							}
							playingSnapshot = snapshotOf(match);
						}
					}
				}
				chat = removed.nickname() + " disconnected.";
			}
			else {
				chat = removed.nickname() + " left the room.";
			}
			snapshot = room.snapshot();
		}
		publishState(snapshot.id());
		publishChat(snapshot.id(), chat);
		if (playingSnapshot != null) {
			events.publishEvent(new SnapshotEvent(roomId, playingSnapshot));
		}
		if (completed != null) {
			events.publishEvent(new MatchCompletedEvent(roomId, completed));
		}
		if (ended != null) {
			events.publishEvent(new MatchEndEvent(roomId, ended));
		}
		return Optional.of(snapshot);
	}

	/**
	 * Announces a freshly bound joiner. Called by the socket layer after it has attached the
	 * connection to the room, so the joiner receives the first ROOM_STATE as well.
	 */
	public void announceJoin(UUID roomId, String nickname) {
		publishState(roomId);
		publishChat(roomId, nickname + " joined the room.");
	}

	/** Advances lobby timers and re-broadcasts running timers once per second. */
	public void lobbyTick() {
		Instant now = clock.instant();
		Set<UUID> changed = new LinkedHashSet<>();
		Set<UUID> startedMatches = new LinkedHashSet<>();
		synchronized (this) {
			for (Room room : manager.rooms()) {
				if (room.phase() == RoomPhase.WAITING && room.timer() != null
						&& room.timer().expired(now)) {
					if (room.size() >= Room.MIN_PLAYERS) {
						startCountdown(room, now);
					}
					else {
						room.timer(null);
					}
					changed.add(room.id());
				}
				else if (room.phase() == RoomPhase.COUNTDOWN) {
					if (room.size() < Room.MIN_PLAYERS) {
						cancelCountdown(room);
						changed.add(room.id());
					}
					else if (room.timer() != null && room.timer().expired(now)) {
						startMatch(room);
						startedMatches.add(room.id());
						changed.add(room.id());
					}
				}
				if (room.timer() != null) {
					long last = lastStateBroadcast.getOrDefault(room.id(), 0L);
					if (now.toEpochMilli() - last >= ROOM_STATE_INTERVAL_MS) {
						lastStateBroadcast.put(room.id(), now.toEpochMilli());
						changed.add(room.id());
					}
				}
			}
		}
		changed.forEach(this::publishState);
		for (UUID roomId : startedMatches) {
			events.publishEvent(new MatchStartEvent(roomId));
			snapshot(roomId).ifPresent(room -> {
				Room live = manager.get(roomId).orElse(null);
				if (live != null && live.match() != null) {
					events.publishEvent(new SnapshotEvent(roomId, snapshotOf(live.match())));
				}
			});
		}
	}

	/** One fixed authoritative step for a playing room. */
	public void tickMatch(UUID roomId) {
		Room room = manager.get(roomId).orElse(null);
		if (room == null) {
			return;
		}
		TilesPayload tiles = null;
		SnapshotPayload snapshot;
		List<String> eliminations;
		MatchEndPayload ended = null;
		MatchRecord completed = null;
		synchronized (room) {
			if (room.phase() != RoomPhase.PLAYING) {
				return;
			}
			MatchSession match = room.match();
			if (match == null || match.finished()) {
				return;
			}
			boolean tilesChanged = match.applyPending();
			GameEngine.StepResult step = match.engine().step(GameConstants.SERVER_TICK_MS);
			tilesChanged |= step.tilesChanged();
			eliminations = step.eliminatedNicknames();
			if (match.engine().finished()) {
				match.finish(match.engine().result());
				room.phase(RoomPhase.FINISHED);
				Instant endedAt = clock.instant();
				ended = matchEndPayload(match, endedAt);
				completed = matchRecord(match, endedAt);
			}
			snapshot = snapshotOf(match);
			if (tilesChanged) {
				tiles = new TilesPayload(match.engine().tiles());
			}
		}
		if (tiles != null) {
			events.publishEvent(new TilesEvent(roomId, tiles.tiles()));
		}
		events.publishEvent(new SnapshotEvent(roomId, snapshot));
		for (String nickname : eliminations) {
			events.publishEvent(new SystemChatEvent(roomId, nickname + " was eliminated."));
		}
		if (completed != null) {
			events.publishEvent(new MatchCompletedEvent(roomId, completed));
		}
		if (ended != null) {
			events.publishEvent(new MatchEndEvent(roomId, ended));
		}
	}

	/** Routes one intention; the slot always comes from the socket's session. */
	public ActionStatus act(UUID roomId, UUID playerId, MatchAction.Kind kind, Direction direction) {
		Room room = manager.get(roomId).orElse(null);
		if (room == null) {
			return ActionStatus.NOT_PLAYING;
		}
		synchronized (room) {
			MatchSession match = room.match();
			if (match == null) {
				return ActionStatus.NOT_PLAYING;
			}
			if (match.finished() || room.phase() == RoomPhase.FINISHED) {
				return ActionStatus.MATCH_FINISHED;
			}
			if (room.phase() != RoomPhase.PLAYING) {
				return ActionStatus.NOT_PLAYING;
			}
			Participant participant = match.participant(playerId);
			if (participant == null) {
				return ActionStatus.INVALID;
			}
			PlayerState player = match.engine().players()
				.stream()
				.filter(candidate -> candidate.slot() == participant.slot())
				.findFirst()
				.orElse(null);
			if (player == null || !player.alive()) {
				return ActionStatus.NOT_ALIVE;
			}
			if (kind == MatchAction.Kind.MOVE && direction == null) {
				return ActionStatus.INVALID;
			}
			match.enqueue(new MatchAction(kind, participant.slot(), direction));
		}
		return ActionStatus.OK;
	}

	public Optional<MatchStartPayload> matchStart(UUID roomId, UUID playerId) {
		Room room = manager.get(roomId).orElse(null);
		if (room == null) {
			return Optional.empty();
		}
		MatchSession match = room.match();
		if (match == null) {
			return Optional.empty();
		}
		Participant you = match.participant(playerId);
		if (you == null) {
			return Optional.empty();
		}
		List<MatchStartPayload.MatchPlayer> players = match.participants()
			.stream()
			.map(participant -> new MatchStartPayload.MatchPlayer(participant.playerId(),
					participant.nickname(), participant.slot(), Corner.forSlot(participant.slot())))
			.toList();
		return Optional.of(new MatchStartPayload(match.matchId(),
				new MatchStartPayload.You(you.playerId(), you.slot()),
				new MatchStartPayload.Config(GameConstants.COLS, GameConstants.ROWS,
						GameConstants.SERVER_TICK_MS, GameConstants.INTERPOLATION_DELAY_MS),
				players, match.engine().tiles(), match.startedAt().toString()));
	}

	public List<UUID> playingRoomIds() {
		return manager.rooms()
			.stream()
			.filter(room -> room.phase() == RoomPhase.PLAYING)
			.map(Room::id)
			.toList();
	}

	public Optional<RoomSnapshot> snapshot(UUID roomId) {
		return manager.get(roomId).map(Room::snapshot);
	}

	public List<RoomSnapshot> snapshots() {
		List<RoomSnapshot> snapshots = new ArrayList<>();
		manager.rooms().forEach(room -> snapshots.add(room.snapshot()));
		return List.copyOf(snapshots);
	}

	public int roomCount() {
		return manager.roomCount();
	}

	private void startMatch(Room room) {
		Instant now = clock.instant();
		List<Participant> participants = new ArrayList<>();
		int slot = 0;
		for (RoomPlayer member : room.members()) {
			room.assignSlot(member.playerId(), slot);
			participants.add(new Participant(member.playerId(), member.nickname(), slot));
			slot++;
		}
		GameEngine engine = new GameEngine(participants, System.nanoTime());
		MatchSession match = new MatchSession(UUID.randomUUID(), now, engine, participants);
		room.match(match);
		room.phase(RoomPhase.PLAYING);
		room.timer(null);
	}

	private SnapshotPayload snapshotOf(MatchSession match) {
		var snapshot = match.engine().snapshot();
		return new SnapshotPayload(snapshot.tick(), snapshot.players());
	}

	private MatchRecord matchRecord(MatchSession match, Instant endedAt) {
		MatchResult result = match.result();
		List<MatchRecord.ParticipantRecord> participants = new ArrayList<>();
		for (MatchResult.PlayerResult player : result.players()) {
			participants.add(new MatchRecord.ParticipantRecord(player.playerId(), player.nickname(),
					player.slot(), player.corner(), player.remainingLives(), player.outcome()));
		}
		return new MatchRecord(match.matchId(), match.startedAt(), endedAt, result.outcome(),
				result.winnerPlayerId(), List.copyOf(participants));
	}

	private MatchEndPayload matchEndPayload(MatchSession match, Instant endedAt) {
		MatchResult result = match.result();
		long duration = Math.max(0, Duration.between(match.startedAt(), endedAt).toSeconds());
		MatchEndPayload.Winner winner = null;
		List<MatchEndPayload.EndPlayer> players = new ArrayList<>();
		for (MatchResult.PlayerResult player : result.players()) {
			players.add(new MatchEndPayload.EndPlayer(player.playerId(), player.nickname(), player.slot(),
					player.remainingLives(), player.outcome()));
			if (player.playerId().equals(result.winnerPlayerId())) {
				winner = new MatchEndPayload.Winner(player.playerId(), player.nickname());
			}
		}
		return new MatchEndPayload(match.matchId(), result.outcome(), winner, List.copyOf(players),
				match.startedAt().toString(), endedAt.toString(), duration);
	}

	private void startCountdown(Room room, Instant now) {
		room.phase(RoomPhase.COUNTDOWN);
		room.timer(new LobbyTimer(TimerKind.COUNTDOWN, now.plusMillis(COUNTDOWN_MS)));
		lastStateBroadcast.put(room.id(), now.toEpochMilli());
	}

	private void cancelCountdown(Room room) {
		room.phase(RoomPhase.WAITING);
		room.timer(null);
		room.clearSlots();
	}

	private void publishState(UUID roomId) {
		events.publishEvent(new RoomStateEvent(roomId));
	}

	private void publishChat(UUID roomId, String text) {
		events.publishEvent(new SystemChatEvent(roomId, text));
	}

}
