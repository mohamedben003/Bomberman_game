package com.bomberman.room.dto;

import com.bomberman.game.model.Corner;

import java.util.List;
import java.util.UUID;

/** {@code MATCH_START}: the map, the compacted slots and the per-recipient slot. */
public record MatchStartPayload(UUID matchId, You you, Config config, List<MatchPlayer> players, int[] tiles,
		String startedAt) {

	public record You(UUID playerId, int slot) {
	}

	public record Config(int cols, int rows, int serverTickMs, int interpolationDelayMs) {
	}

	public record MatchPlayer(UUID playerId, String nickname, int slot, Corner corner) {
	}

}
