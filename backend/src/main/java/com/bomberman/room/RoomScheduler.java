package com.bomberman.room;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Lobby timers run at 5 Hz so 1 Hz ROOM_STATE updates and phase changes stay punctual. */
@Component
public class RoomScheduler {

	private static final Logger log = LoggerFactory.getLogger(RoomScheduler.class);

	private final RoomService rooms;

	public RoomScheduler(RoomService rooms) {
		this.rooms = rooms;
	}

	@Scheduled(fixedRate = 200)
	public void lobbyTick() {
		try {
			rooms.lobbyTick();
		}
		catch (RuntimeException exception) {
			log.error("Lobby tick failed", exception);
		}
	}

}
