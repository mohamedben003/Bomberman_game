package com.bomberman.room.event;

import com.bomberman.room.dto.MatchEndPayload;

/** Latched match completion, sent once after the transaction committed. */
public record MatchEndEvent(String roomId, MatchEndPayload payload) {
}
