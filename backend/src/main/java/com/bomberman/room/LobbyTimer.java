package com.bomberman.room;

import java.time.Instant;

/**
 * One running or paused lobby timer. {@code secondsLeft} is {@code ceil(remainingMs / 1000)} so a
 * fresh 20-second timer displays 20, and clients can render a smooth local countdown from
 * {@code endsAt}. A paused timer keeps the remaining milliseconds and does not expire.
 */
public record LobbyTimer(TimerKind kind, Instant endsAt, boolean paused, long remainingMs) {

	public static LobbyTimer running(TimerKind kind, Instant endsAt) {
		return new LobbyTimer(kind, endsAt, false, 0);
	}

	/** Freezes the timer at its current remaining time. */
	public LobbyTimer pause(Instant now) {
		return new LobbyTimer(kind, null, true, remainingMs(now));
	}

	/** Restarts a paused timer with the remaining time. */
	public LobbyTimer resume(Instant now) {
		if (!paused) {
			return this;
		}
		return new LobbyTimer(kind, now.plusMillis(remainingMs), false, 0);
	}

	public long remainingMs(Instant now) {
		if (paused) {
			return remainingMs;
		}
		return Math.max(0, endsAt.toEpochMilli() - now.toEpochMilli());
	}

	public long secondsLeft(Instant now) {
		long remaining = remainingMs(now);
		if (remaining <= 0) {
			return 0;
		}
		return (remaining + 999) / 1000;
	}

	public boolean expired(Instant now) {
		return !paused && !endsAt.isAfter(now);
	}

}
