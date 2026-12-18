package com.bomberman.room;

import com.bomberman.game.GameConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * One scheduler for every playing room. A nano-time accumulator runs fixed 33 ms steps and caps
 * catch-up so a paused process cannot spiral. Rooms do their own locking; this loop only decides
 * how many steps to ask for.
 */
@Component
public class RoomTickService {

	private static final Logger log = LoggerFactory.getLogger(RoomTickService.class);
	private static final long STEP_NANOS = GameConstants.SERVER_TICK_MS * 1_000_000L;

	private final RoomService rooms;
	private long lastNanos = System.nanoTime();
	private long accumulator;

	public RoomTickService(RoomService rooms) {
		this.rooms = rooms;
	}

	@Scheduled(fixedDelay = 5)
	public synchronized void tick() {
		long now = System.nanoTime();
		accumulator += Math.max(0, now - lastNanos);
		lastNanos = now;
		int steps = (int) (accumulator / STEP_NANOS);
		if (steps <= 0) {
			return;
		}
		accumulator -= (long) steps * STEP_NANOS;
		steps = Math.min(steps, GameConstants.MAX_CATCHUP_TICKS);

		List<UUID> playing = rooms.playingRoomIds();
		if (playing.isEmpty()) {
			return;
		}
		try {
			for (int step = 0; step < steps; step++) {
				for (UUID roomId : playing) {
					rooms.tickMatch(roomId);
				}
			}
		}
		catch (RuntimeException exception) {
			log.error("Match tick failed", exception);
		}
	}

}
