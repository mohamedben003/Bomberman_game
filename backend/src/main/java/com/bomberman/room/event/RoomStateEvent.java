package com.bomberman.room.event;

import java.util.UUID;

/** A room's membership, phase or timer changed; every member needs a fresh ROOM_STATE. */
public record RoomStateEvent(UUID roomId) {
}
