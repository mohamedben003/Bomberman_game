package com.bomberman.room;

import java.util.List;
import java.util.UUID;

/** Immutable copy of a room at one instant. Built under the room lock. */
public record RoomSnapshot(String id, RoomPhase phase, List<Member> members, LobbyTimer timer,
		UUID hostPlayerId, boolean locked) {

	public record Member(UUID playerId, String nickname, Integer slot, boolean connected, boolean bot) {
	}

	public int count() {
		return members.size();
	}

}
