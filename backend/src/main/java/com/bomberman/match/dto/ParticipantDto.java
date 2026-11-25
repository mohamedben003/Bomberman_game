package com.bomberman.match.dto;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.PlayerOutcome;

import java.util.UUID;

public record ParticipantDto(UUID playerId, String nickname, int slot, Corner corner, int remainingLives,
		PlayerOutcome result) {
}
