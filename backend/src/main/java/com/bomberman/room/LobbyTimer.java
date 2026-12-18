package com.bomberman.room;

import java.time.Instant;

/**
 * One running lobby timer. {@code secondsLeft} is {@code ceil(remainingMs / 1000)} so a fresh
 * 20-second timer displays 20, and clients can render a smooth local countdown from
 * {@code endsAt}.
 */
public record LobbyTimer(TimerKind kind, Instant endsAt) {

	public long secondsLeft(Instant now) {
		long remaining = endsAt.toEpochMilli() - now.toEpochMilli();
		if (remaining <= 0) {
			return 0;
		}
		return (remaining + 999) / 1000;
	}

	public boolean expired(Instant now) {
		return !endsAt.isAfter(now);
	}

}
