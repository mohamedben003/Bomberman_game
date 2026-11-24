package com.bomberman.room.dto;

import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.PlayerOutcome;

import java.util.List;
import java.util.UUID;

/** {@code MATCH_END}: sent once, after the completed match is committed. */
public record MatchEndPayload(UUID matchId, MatchOutcome outcome, Winner winner, List<EndPlayer> players,
		String startedAt, String endedAt, long durationSeconds) {

	public record Winner(UUID playerId, String nickname) {
	}

	public record EndPlayer(UUID playerId, String nickname, int slot, int remainingLives, PlayerOutcome result) {
	}

}
