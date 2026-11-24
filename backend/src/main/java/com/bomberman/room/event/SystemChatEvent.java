package com.bomberman.room.event;

import java.util.UUID;

/** Server-authored chat line (join, leave, elimination) scoped to one room. */
public record SystemChatEvent(UUID roomId, String text) {
}
