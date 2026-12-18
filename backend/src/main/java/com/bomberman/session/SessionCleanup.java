package com.bomberman.session;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Drops guest sessions that were never used or somehow outlived their TTL. */
@Component
public class SessionCleanup {

	private final SessionService sessions;

	public SessionCleanup(SessionService sessions) {
		this.sessions = sessions;
	}

	@Scheduled(fixedDelay = 300_000)
	public void pruneExpired() {
		sessions.pruneExpired();
	}

}
