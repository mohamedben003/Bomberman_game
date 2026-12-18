package com.bomberman.game.model;

/** A flame cell with an absolute expiry in engine time. Overlapping flames keep the later one. */
public final class Flame {

	private final int cell;
	private long expiresAt;

	public Flame(int cell, long expiresAt) {
		this.cell = cell;
		this.expiresAt = expiresAt;
	}

	public int cell() {
		return cell;
	}

	public long expiresAt() {
		return expiresAt;
	}

	public void extendTo(long expiresAt) {
		this.expiresAt = Math.max(this.expiresAt, expiresAt);
	}

}
