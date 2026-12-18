package com.bomberman.room.event;

import java.util.UUID;

/** The countdown ended and the match is starting; each player receives their MATCH_START. */
public record MatchStartEvent(UUID roomId) {
}
