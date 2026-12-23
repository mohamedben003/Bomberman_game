package com.bomberman.room;

import com.bomberman.session.GuestSession;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * One in-memory room. Membership is kept in join order. Mutations happen under this monitor;
 * network I/O and database writes never run while the lock is held.
 */
public final class Room {

	public static final int MAX_PLAYERS = 4;
	public static final int MIN_PLAYERS = 2;

	private final String id;
	private final Instant createdAt;
	private final Map<UUID, RoomPlayer> members = new LinkedHashMap<>();
	private RoomPhase phase = RoomPhase.WAITING;
	private LobbyTimer timer;
	private MatchSession match;
	private boolean locked;

	public Room(String id, Instant createdAt) {
		this.id = id;
		this.createdAt = createdAt;
	}

	public String id() {
		return id;
	}

	public Instant createdAt() {
		return createdAt;
	}

	public synchronized RoomPhase phase() {
		return phase;
	}

	public synchronized void phase(RoomPhase phase) {
		this.phase = phase;
	}

	public synchronized LobbyTimer timer() {
		return timer;
	}

	public synchronized void timer(LobbyTimer timer) {
		this.timer = timer;
	}

	public synchronized MatchSession match() {
		return match;
	}

	public synchronized void match(MatchSession match) {
		this.match = match;
	}

	public synchronized boolean locked() {
		return locked;
	}

	public synchronized void locked(boolean locked) {
		this.locked = locked;
	}

	/** The host is the earliest-joined member still in the room. */
	public synchronized UUID hostId() {
		return members.isEmpty() ? null : members.keySet().iterator().next();
	}

	public synchronized boolean isHost(UUID playerId) {
		return playerId != null && playerId.equals(hostId());
	}

	public synchronized boolean hasNickname(String nickname) {
		return members.values()
			.stream()
			.anyMatch(member -> member.nickname().equalsIgnoreCase(nickname));
	}

	public synchronized boolean contains(UUID playerId) {
		return members.containsKey(playerId);
	}

	public synchronized int size() {
		return members.size();
	}

	public synchronized boolean isFull() {
		return members.size() >= MAX_PLAYERS;
	}

	public synchronized boolean isEmpty() {
		return members.isEmpty();
	}

	/** True when at least one member is still a real socket. */
	public synchronized boolean hasHumans() {
		return members.values().stream().anyMatch(member -> !member.bot());
	}

	public synchronized boolean hasBot() {
		return members.values().stream().anyMatch(RoomPlayer::bot);
	}

	public synchronized List<RoomPlayer> members() {
		return List.copyOf(members.values());
	}

	public synchronized Optional<RoomPlayer> member(UUID playerId) {
		return Optional.ofNullable(members.get(playerId));
	}

	/**
	 * Adds a member in join order.
	 *
	 * @throws NicknameTakenException when the trimmed nickname collides case-insensitively
	 * @throws RoomFullException when four players are already present
	 */
	public synchronized RoomPlayer add(GuestSession guest) {
		if (members.size() >= MAX_PLAYERS) {
			throw new RoomFullException();
		}
		if (hasNickname(guest.nickname())) {
			throw new NicknameTakenException(guest.nickname());
		}
		RoomPlayer member = new RoomPlayer(guest);
		members.put(guest.playerId(), member);
		return member;
	}

	/** Adds a bot member. The caller supplies a synthetic session with a stable player id. */
	public synchronized RoomPlayer addBot(GuestSession botSession) {
		if (members.size() >= MAX_PLAYERS) {
			throw new RoomFullException();
		}
		if (hasNickname(botSession.nickname())) {
			throw new NicknameTakenException(botSession.nickname());
		}
		RoomPlayer member = new RoomPlayer(botSession, true);
		members.put(botSession.playerId(), member);
		return member;
	}

	public synchronized RoomPlayer remove(UUID playerId) {
		return members.remove(playerId);
	}

	public synchronized void assignSlot(UUID playerId, int slot) {
		RoomPlayer member = members.get(playerId);
		if (member != null) {
			member.slot(slot);
		}
	}

	public synchronized void clearSlots() {
		members.values().forEach(member -> member.slot(null));
	}

	public synchronized RoomSnapshot snapshot() {
		List<RoomSnapshot.Member> rows = members.values()
			.stream()
			.map(member -> new RoomSnapshot.Member(member.playerId(), member.nickname(), member.slot(),
					member.connected(), member.bot()))
			.toList();
		return new RoomSnapshot(id, phase, rows, timer, hostId(), locked);
	}

}
