package com.bomberman.room.event;

import com.bomberman.room.dto.SnapshotPayload;

import java.util.UUID;

/** One authoritative tick, broadcast unchanged to the whole room. */
public record SnapshotEvent(UUID roomId, SnapshotPayload snapshot) {
}
