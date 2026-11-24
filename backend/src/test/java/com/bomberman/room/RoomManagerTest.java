package com.bomberman.room;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RoomManagerTest {

	private final RoomManager rooms = new RoomManager();

	@Test
	void storesAndFindsRoomsById() {
		Room room = new Room(UUID.randomUUID(), Instant.parse("2026-11-23T18:00:00Z"));
		rooms.add(room);

		assertThat(rooms.get(room.id())).contains(room);
		assertThat(rooms.roomCount()).isOne();
		assertThat(rooms.rooms()).containsExactly(room);
	}

	@Test
	void removingAnUnknownRoomIsHarmless() {
		assertThat(rooms.remove(UUID.randomUUID())).isNull();
		assertThat(rooms.roomCount()).isZero();
	}

	@Test
	void removingARoomReleasesIt() {
		Room room = new Room(UUID.randomUUID(), Instant.now());
		rooms.add(room);

		assertThat(rooms.remove(room.id())).isSameAs(room);
		assertThat(rooms.get(room.id())).isEmpty();
	}

}
