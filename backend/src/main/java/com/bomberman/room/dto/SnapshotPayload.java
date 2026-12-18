package com.bomberman.room.dto;

import com.bomberman.game.model.PlayerSnapshot;

import java.util.List;

/** {@code SNAPSHOT}: identical bytes for every player in the room. */
public record SnapshotPayload(int tick, List<PlayerSnapshot> players) {
}
