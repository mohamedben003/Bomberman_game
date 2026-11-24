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
public record RoomStatePayload(UUID roomId, RoomPhase phase, YouPlayer you, List<LobbyPlayer> players, int count,
		int maxPlayers, LobbyTimer timer) {

	public static RoomStatePayload forPlayer(RoomSnapshot room, UUID viewerId, Instant now) {
		List<LobbyPlayer> players = room.members()
			.stream()
			.map(member -> new LobbyPlayer(member.playerId(), member.nickname(), member.slot(),
					member.connected()))
			.toList();
		RoomSnapshot.Member viewer = room.members()
			.stream()
			.filter(member -> member.playerId().equals(viewerId))
			.findFirst()
			.orElse(null);
		YouPlayer you = viewer == null ? new YouPlayer(viewerId, "", null)
				: new YouPlayer(viewer.playerId(), viewer.nickname(), viewer.slot());
		LobbyTimer timer = room.timer() == null ? null
				: new LobbyTimer(room.timer().kind().name(), room.timer().secondsLeft(now),
						room.timer().endsAt().toEpochMilli());
		return new RoomStatePayload(room.id(), room.phase(), you, players, players.size(),
				com.bomberman.room.Room.MAX_PLAYERS, timer);
	}

	public record YouPlayer(UUID playerId, String nickname, Integer slot) {
	}

	public record LobbyPlayer(UUID playerId, String nickname, Integer slot, boolean connected) {
	}

	public record LobbyTimer(String kind, long secondsLeft, long endsAtEpochMs) {

		public LobbyTimer(TimerKind kind, long secondsLeft, long endsAtEpochMs) {
			this(kind.name(), secondsLeft, endsAtEpochMs);
		}

	}

}
