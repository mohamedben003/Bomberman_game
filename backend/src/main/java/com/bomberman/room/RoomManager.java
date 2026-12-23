package com.bomberman.room;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** In-memory room storage. Matchmaking and phase transitions live in {@link RoomService}. */
@Component
public class RoomManager {

	private final Map<String, Room> rooms = new LinkedHashMap<>();

	public synchronized void add(Room room) {
		rooms.put(room.id(), room);
	}

	public synchronized Optional<Room> get(String roomId) {
		return Optional.ofNullable(rooms.get(roomId));
	}

	public synchronized Room remove(String roomId) {
		return rooms.remove(roomId);
	}

	public synchronized int roomCount() {
		return rooms.size();
	}

	public synchronized List<Room> rooms() {
		return new ArrayList<>(rooms.values());
	}

}
