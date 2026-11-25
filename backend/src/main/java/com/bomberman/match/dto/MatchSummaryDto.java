package com.bomberman.match.dto;

import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.PlayerOutcome;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code GET /api/matches} row: enough for the list without fetching every detail. */
public record MatchSummaryDto(UUID matchId, Instant startedAt, Instant endedAt, long durationSeconds,
		MatchOutcome outcome, String winnerNickname, int playerCount, List<SummaryParticipant> participants) {

	public record SummaryParticipant(UUID playerId, String nickname, PlayerOutcome result) {
	}

}
