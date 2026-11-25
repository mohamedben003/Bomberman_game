package com.bomberman.match.dto;

import com.bomberman.game.model.MatchOutcome;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MatchDetailsDto(UUID matchId, Instant startedAt, Instant endedAt, long durationSeconds,
		MatchOutcome outcome, Winner winner, List<ParticipantDto> participants) {

	public record Winner(UUID playerId, String nickname) {
	}

}
