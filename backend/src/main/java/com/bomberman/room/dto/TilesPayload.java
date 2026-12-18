package com.bomberman.room.dto;

/** Full tile array, sent only when at least one tile changed. Always precedes the snapshot. */
public record TilesPayload(int[] tiles) {
}
