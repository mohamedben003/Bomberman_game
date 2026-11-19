package com.bomberman.game.model;

import java.util.List;
import java.util.UUID;

/** Final match result produced by the engine exactly once. */
public record MatchResult(MatchOutcome outcome, UUID winnerPlayerId, List<PlayerResult> players) {

	public record PlayerResult(UUID playerId, String nickname, int slot, Corner corner, int remainingLives,
			PlayerOutcome outcome) {
	}

}
