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
	/** Stable player row for every bot, created by the V2 migration. */
	public static final UUID BOT_PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-00000000b07b");
	public static final String BOT_NICKNAME = "Bot";
	private static final long ROOM_STATE_INTERVAL_MS = 1_000;

	private final RoomManager manager;
	private final Clock clock;
	private final ApplicationEventPublisher events;
	private final Map<String, Long> lastStateBroadcast = new ConcurrentHashMap<>();

	public RoomService(RoomManager manager, Clock clock, ApplicationEventPublisher events) {
		this.manager = manager;
		this.clock = clock;
		this.events = events;
	}

	/** Automatic matchmaking: joins an open public room or creates a new one. */
	public RoomSnapshot join(GuestSession guest) {
		return join(guest, null);
	}

	/**
	 * Joins a room. A blank {@code requestedRoomCode} uses automatic matchmaking and skips locked
	 * rooms. A code targets that exact room, even when it is locked.
	 */
	public RoomSnapshot join(GuestSession guest, String requestedRoomCode) {
		String code = RoomCode.normalize(requestedRoomCode);
		if (code != null && !RoomCode.isValid(code)) {
			throw new RoomNotFoundException();
		}
		RoomSnapshot snapshot;
		synchronized (this) {
			Instant now = clock.instant();
			Room room;
			if (code != null) {
				room = manager.get(code).orElseThrow(RoomNotFoundException::new);
				if (room.phase() != RoomPhase.WAITING) {
					throw new RoomClosedException();
				}
				if (room.isFull()) {
					throw new RoomFullException();
				}
			}
			else {
				room = manager.rooms()
					.stream()
					.filter(candidate -> candidate.phase() == RoomPhase.WAITING && !candidate.isFull()
							&& !candidate.locked())
					.findFirst()
					.orElse(null);
				if (room == null) {
					room = new Room(uniqueCode(), now);
					manager.add(room);
				}
			}
			if (room.hasNickname(guest.nickname())) {
				throw new NicknameTakenException(guest.nickname());
			}
			room.add(guest);
			if (room.size() >= Room.MAX_PLAYERS) {
				startCountdown(room, now);
			}
			else if (room.size() == 1 && room.timer() == null) {
				room.timer(LobbyTimer.running(TimerKind.WAITING, now.plusMillis(WAITING_MS)));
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
	 * Creates a new private solo room with the guest and one bot. The room is locked, so automatic
	 * matchmaking never adds strangers. The caller starts the match right after binding the socket
	 * (see {@link #startNow(String, UUID)}).
	 */
	public RoomSnapshot joinSolo(GuestSession guest) {
		RoomSnapshot snapshot;
		synchronized (this) {
			Instant now = clock.instant();
			Room room = new Room(uniqueCode(), now);
			manager.add(room);
			room.locked(true);
			room.add(guest);
			room.addBot(new GuestSession(UUID.randomUUID(), BOT_PLAYER_ID, botNickname(room), now));
			lastStateBroadcast.put(room.id(), now.toEpochMilli());
			snapshot = room.snapshot();
		}
		return snapshot;
	}

	/**
	 * Removes a player. During the countdown a departure below two players cancels it; during a
	 * match the player forfeits their lives and the winner check runs for everyone else. A room
	 * without any human member left is closed.
	 */
	public Optional<RoomSnapshot> leave(String roomId, UUID playerId) {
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
			boolean hasHumans = room.hasHumans();
			if (!hasHumans && phaseBefore != RoomPhase.PLAYING) {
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
			if (!hasHumans) {
				// Solo room: the match result is already captured above; drop the room itself.
				manager.remove(roomId);
				lastStateBroadcast.remove(roomId);
			}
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
	public void announceJoin(String roomId, String nickname) {
		publishState(roomId);
		publishChat(roomId, nickname + " joined the room.");
	}

	/** Host toggles whether automatic matchmaking may add strangers to the room. */
	public ActionStatus setLocked(String roomId, UUID playerId, boolean locked) {
		synchronized (this) {
			Room room = manager.get(roomId).orElse(null);
			if (room == null) {
				return ActionStatus.NOT_PLAYING;
			}
			ActionStatus check = checkHost(room, playerId);
			if (check != ActionStatus.OK) {
				return check;
			}
			if (!lobbyPhase(room)) {
				return ActionStatus.NOT_PLAYING;
			}
			room.locked(locked);
			lastStateBroadcast.put(room.id(), clock.instant().toEpochMilli());
		}
		publishState(roomId);
		return ActionStatus.OK;
	}

	/** Host freezes the waiting or countdown timer. */
	public ActionStatus pauseTimer(String roomId, UUID playerId) {
		synchronized (this) {
			Room room = manager.get(roomId).orElse(null);
			if (room == null) {
				return ActionStatus.NOT_PLAYING;
			}
			ActionStatus check = checkHost(room, playerId);
			if (check != ActionStatus.OK) {
				return check;
			}
			if (!lobbyPhase(room)) {
				return ActionStatus.NOT_PLAYING;
			}
			LobbyTimer timer = room.timer();
			if (timer == null || timer.paused()) {
				return ActionStatus.INVALID;
			}
			Instant now = clock.instant();
			room.timer(timer.pause(now));
			lastStateBroadcast.put(room.id(), now.toEpochMilli());
		}
		publishState(roomId);
		return ActionStatus.OK;
	}

	/** Host resumes a paused timer with the time that was left. */
	public ActionStatus resumeTimer(String roomId, UUID playerId) {
		synchronized (this) {
			Room room = manager.get(roomId).orElse(null);
			if (room == null) {
				return ActionStatus.NOT_PLAYING;
			}
			ActionStatus check = checkHost(room, playerId);
			if (check != ActionStatus.OK) {
				return check;
			}
			if (!lobbyPhase(room)) {
				return ActionStatus.NOT_PLAYING;
			}
			LobbyTimer timer = room.timer();
			if (timer == null || !timer.paused()) {
				return ActionStatus.INVALID;
			}
			Instant now = clock.instant();
			room.timer(timer.resume(now));
			lastStateBroadcast.put(room.id(), now.toEpochMilli());
		}
		publishState(roomId);
		return ActionStatus.OK;
	}

	/** Host starts the match right away, with two players or more. */
	public ActionStatus startNow(String roomId, UUID playerId) {
		synchronized (this) {
			Room room = manager.get(roomId).orElse(null);
			if (room == null) {
				return ActionStatus.NOT_PLAYING;
			}
			ActionStatus check = checkHost(room, playerId);
			if (check != ActionStatus.OK) {
				return check;
			}
			if (!lobbyPhase(room)) {
				return ActionStatus.NOT_PLAYING;
			}
			if (room.size() < Room.MIN_PLAYERS) {
				return ActionStatus.NOT_ENOUGH_PLAYERS;
			}
			Instant now = clock.instant();
			startMatch(room);
			lastStateBroadcast.put(room.id(), now.toEpochMilli());
		}
		publishState(roomId);
		announceMatchStart(roomId);
		return ActionStatus.OK;
	}

	/**
	 * Any member returns a finished room to the waiting phase for another match. A solo room
	 * (one human plus a bot) starts the next match right away instead of waiting. A member who
	 * sends it after another member already returned (or after the next match started) only gets
	 * the current state again: the room is reset once, never twice, so a double click or a second
	 * player cannot fail.
	 */
	public ActionStatus backToRoom(String roomId, UUID playerId) {
		boolean restarted = false;
		synchronized (this) {
			Room room = manager.get(roomId).orElse(null);
			if (room == null) {
				return ActionStatus.NOT_PLAYING;
			}
			if (room.member(playerId).isEmpty()) {
				return ActionStatus.INVALID;
			}
			if (room.phase() == RoomPhase.FINISHED) {
				Instant now = clock.instant();
				room.match(null);
				room.phase(RoomPhase.WAITING);
				room.clearSlots();
				room.timer(LobbyTimer.running(TimerKind.WAITING, now.plusMillis(WAITING_MS)));
				lastStateBroadcast.put(room.id(), now.toEpochMilli());
				if (room.hasBot()) {
					startMatch(room);
					restarted = true;
				}
			}
		}
		publishState(roomId);
		if (restarted) {
			announceMatchStart(roomId);
		}
		return ActionStatus.OK;
	}

	/** Advances lobby timers and re-broadcasts running timers once per second. */
	public void lobbyTick() {
		Instant now = clock.instant();
		Set<String> changed = new LinkedHashSet<>();
		Set<String> startedMatches = new LinkedHashSet<>();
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
				if (room.timer() != null && !room.timer().paused()) {
					long last = lastStateBroadcast.getOrDefault(room.id(), 0L);
					if (now.toEpochMilli() - last >= ROOM_STATE_INTERVAL_MS) {
						lastStateBroadcast.put(room.id(), now.toEpochMilli());
						changed.add(room.id());
					}
				}
			}
		}
		changed.forEach(this::publishState);
		for (String roomId : startedMatches) {
			announceMatchStart(roomId);
		}
	}

	/** One fixed authoritative step for a playing room. */
	public void tickMatch(String roomId) {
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
			if (match == null || match.finished() || !match.started()) {
				return;
			}
			boolean tilesChanged = match.applyPending();
			match.applyBots();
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
	public ActionStatus act(String roomId, UUID playerId, MatchAction.Kind kind, Direction direction) {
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

	public Optional<MatchStartPayload> matchStart(String roomId, UUID playerId) {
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

	public List<String> playingRoomIds() {
		return manager.rooms()
			.stream()
			.filter(room -> room.phase() == RoomPhase.PLAYING)
			.map(Room::id)
			.toList();
	}

	public Optional<RoomSnapshot> snapshot(String roomId) {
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
			participants.add(new Participant(member.playerId(), member.nickname(), slot, member.bot()));
			slot++;
		}
		GameEngine engine = new GameEngine(participants, System.nanoTime());
		MatchSession match = new MatchSession(UUID.randomUUID(), now, engine, participants);
		room.match(match);
		room.phase(RoomPhase.PLAYING);
		room.timer(null);
	}

	/**
	 * Sends MATCH_START and the tick 0 snapshot. The match session starts ticking only after both
	 * frames are published, so a parallel scheduler thread cannot slip a tick 1 snapshot in front.
	 */
	private void announceMatchStart(String roomId) {
		events.publishEvent(new MatchStartEvent(roomId));
		Room room = manager.get(roomId).orElse(null);
		if (room == null) {
			return;
		}
		MatchSession match = room.match();
		if (match != null && room.phase() == RoomPhase.PLAYING) {
			events.publishEvent(new SnapshotEvent(roomId, snapshotOf(match)));
			match.start();
		}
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

	/** "Bot", or "Bot 2", "Bot 3"... when a human already uses that nickname. */
	private static String botNickname(Room room) {
		String nickname = BOT_NICKNAME;
		int suffix = 2;
		while (room.hasNickname(nickname)) {
			nickname = BOT_NICKNAME + " " + suffix;
			suffix++;
		}
		return nickname;
	}

	/** Picks a six-character code that no active room uses yet. Caller holds the service lock. */
	private String uniqueCode() {
		String code = RoomCode.generate();
		while (manager.get(code).isPresent()) {
			code = RoomCode.generate();
		}
		return code;
	}

	private void startCountdown(Room room, Instant now) {
		room.phase(RoomPhase.COUNTDOWN);
		room.timer(LobbyTimer.running(TimerKind.COUNTDOWN, now.plusMillis(COUNTDOWN_MS)));
		lastStateBroadcast.put(room.id(), now.toEpochMilli());
	}

	private void cancelCountdown(Room room) {
		room.phase(RoomPhase.WAITING);
		room.timer(null);
		room.clearSlots();
	}

	private static boolean lobbyPhase(Room room) {
		RoomPhase phase = room.phase();
		return phase == RoomPhase.WAITING || phase == RoomPhase.COUNTDOWN;
	}

	private static ActionStatus checkHost(Room room, UUID playerId) {
		if (room.member(playerId).isEmpty()) {
			return ActionStatus.INVALID;
		}
		if (!room.isHost(playerId)) {
			return ActionStatus.NOT_HOST;
		}
		return ActionStatus.OK;
	}

	private void publishState(String roomId) {
		events.publishEvent(new RoomStateEvent(roomId));
	}

	private void publishChat(String roomId, String text) {
		events.publishEvent(new SystemChatEvent(roomId, text));
	}

}
