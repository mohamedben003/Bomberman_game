package com.bomberman.room.event;

/** Server-authored chat line (join, leave, elimination) scoped to one room. */
public record SystemChatEvent(String roomId, String text) {
}
