package com.bomberman.room;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.PlayerOutcome;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything a completed match needs in PostgreSQL, already independent of live state. */
public record MatchRecord(UUID matchId, Instant startedAt, Instant endedAt, MatchOutcome outcome,
		UUID winnerPlayerId, List<ParticipantRecord> participants) {

	public record ParticipantRecord(UUID playerId, String nickname, int slot, Corner corner, int remainingLives,
			PlayerOutcome result) {
	}

}
