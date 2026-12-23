package com.bomberman.ws.dto;

import com.bomberman.room.RoomSnapshot;
import com.bomberman.room.RoomPhase;
import com.bomberman.room.TimerKind;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * {@code ROOM_STATE} payload. {@code you} is per recipient; everything else is identical for
 * the room. Slots are {@code null} until {@code MATCH_START}.
 */
public record RoomStatePayload(String roomId, RoomPhase phase, YouPlayer you, List<LobbyPlayer> players, int count,
		int maxPlayers, LobbyTimer timer, UUID hostPlayerId, boolean locked) {

	public static RoomStatePayload forPlayer(RoomSnapshot room, UUID viewerId, Instant now) {
		List<LobbyPlayer> players = room.members()
			.stream()
			.map(member -> new LobbyPlayer(member.playerId(), member.nickname(), member.slot(),
					member.connected(), member.bot()))
			.toList();
		RoomSnapshot.Member viewer = room.members()
			.stream()
			.filter(member -> member.playerId().equals(viewerId))
			.findFirst()
			.orElse(null);
		YouPlayer you = viewer == null ? new YouPlayer(viewerId, "", null)
				: new YouPlayer(viewer.playerId(), viewer.nickname(), viewer.slot());
		LobbyTimer timer = null;
		if (room.timer() != null) {
			var current = room.timer();
			long endsAt = current.paused() ? now.toEpochMilli() + current.remainingMs(now)
					: current.endsAt().toEpochMilli();
			timer = new LobbyTimer(current.kind(), current.secondsLeft(now), endsAt, current.paused());
		}
		return new RoomStatePayload(room.id(), room.phase(), you, players, players.size(),
				com.bomberman.room.Room.MAX_PLAYERS, timer, room.hostPlayerId(), room.locked());
	}

	public record YouPlayer(UUID playerId, String nickname, Integer slot) {
	}

	public record LobbyPlayer(UUID playerId, String nickname, Integer slot, boolean connected, boolean bot) {
	}

	public record LobbyTimer(String kind, long secondsLeft, long endsAtEpochMs, boolean paused) {

		public LobbyTimer(TimerKind kind, long secondsLeft, long endsAtEpochMs, boolean paused) {
			this(kind.name(), secondsLeft, endsAtEpochMs, paused);
		}

	}

}
