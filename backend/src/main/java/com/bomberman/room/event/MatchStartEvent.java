package com.bomberman.room.event;

/** The countdown ended and the match is starting; each player receives their MATCH_START. */
public record MatchStartEvent(String roomId) {
}
