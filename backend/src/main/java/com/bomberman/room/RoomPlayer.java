package com.bomberman.room;

import com.bomberman.session.GuestSession;

/** Membership row. Slots stay {@code null} until the match starts. */
public final class RoomPlayer {

	private final GuestSession session;
	private final boolean bot;
	private Integer slot;
	private boolean connected = true;

	RoomPlayer(GuestSession session) {
		this(session, false);
	}

	RoomPlayer(GuestSession session, boolean bot) {
		this.session = session;
		this.bot = bot;
	}

	public boolean bot() {
		return bot;
	}

	public GuestSession session() {
		return session;
	}

	public java.util.UUID playerId() {
		return session.playerId();
	}

	public String nickname() {
		return session.nickname();
	}

	public Integer slot() {
		return slot;
	}

	void slot(Integer slot) {
		this.slot = slot;
	}

	public boolean connected() {
		return connected;
	}

	void connected(boolean connected) {
		this.connected = connected;
	}

}
