package com.bomberman.room.event;

/** At least one tile changed during the tick; sent before the matching snapshot. */
public record TilesEvent(String roomId, int[] tiles) {
}
