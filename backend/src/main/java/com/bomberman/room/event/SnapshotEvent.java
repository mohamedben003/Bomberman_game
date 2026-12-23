package com.bomberman.room.event;

import com.bomberman.room.dto.SnapshotPayload;

/** One authoritative tick, broadcast unchanged to the whole room. */
public record SnapshotEvent(String roomId, SnapshotPayload snapshot) {
}
