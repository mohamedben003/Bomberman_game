package com.bomberman.ws;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Chat is limited per player, not per socket, so a rejoin cannot bypass the window. */
@Component
public class ChatRateLimiter {

	private static final long WINDOW_MS = 5_000;
	private static final int MAX_MESSAGES = 5;

	private final Clock clock;
	private final Map<UUID, Deque<Long>> windows = new ConcurrentHashMap<>();

	public ChatRateLimiter(Clock clock) {
		this.clock = clock;
	}

	public boolean allow(UUID playerId) {
		long now = clock.millis();
		Deque<Long> window = windows.computeIfAbsent(playerId, ignored -> new ArrayDeque<>());
		synchronized (window) {
			while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_MS) {
				window.pollFirst();
			}
			if (window.size() >= MAX_MESSAGES) {
				return false;
			}
			window.addLast(now);
			return true;
		}
	}

	public void forget(UUID playerId) {
		windows.remove(playerId);
	}

}
