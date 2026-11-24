package com.bomberman.room.event;

import com.bomberman.room.dto.MatchEndPayload;

import java.util.UUID;

/** Latched match completion, sent once after the transaction committed. */
public record MatchEndEvent(UUID roomId, MatchEndPayload payload) {
}
