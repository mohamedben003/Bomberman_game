package com.bomberman.room.event;

import java.util.UUID;

/** At least one tile changed during the tick; sent before the matching snapshot. */
public record TilesEvent(UUID roomId, int[] tiles) {
}
