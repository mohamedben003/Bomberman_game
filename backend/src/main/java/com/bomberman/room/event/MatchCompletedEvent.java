package com.bomberman.room.event;

import com.bomberman.room.MatchRecord;

import java.util.UUID;

/**
 * The match is latched and must be committed before {@code MATCH_END}. Published synchronously,
 * so a listener's transaction finishes before the result broadcast is published.
 */
public record MatchCompletedEvent(UUID roomId, MatchRecord record) {
}
