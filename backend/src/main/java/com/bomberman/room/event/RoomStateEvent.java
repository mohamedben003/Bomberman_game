package com.bomberman.room.event;

/** A room's membership, phase or timer changed; every member needs a fresh ROOM_STATE. */
public record RoomStateEvent(String roomId) {
}
