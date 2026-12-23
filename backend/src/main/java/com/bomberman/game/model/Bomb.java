package com.bomberman.game.model;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * One placed bomb. The range is captured at placement, so later flame upgrades do not change it.
 * The owner may leave the bomb's cell; once their hitbox no longer overlaps it, the bomb is solid
 * for everybody, including the owner.
 */
public final class Bomb {

	private final long id;
	private final int ownerSlot;
	private int cellX;
	private int cellY;
	private final int range;
	private long explodeAt;
	private final Set<Integer> passableSlots = new LinkedHashSet<>();

	public Bomb(long id, int ownerSlot, int cellX, int cellY, int range, long explodeAt) {
		this.id = id;
		this.ownerSlot = ownerSlot;
		this.cellX = cellX;
		this.cellY = cellY;
		this.range = range;
		this.explodeAt = explodeAt;
		this.passableSlots.add(ownerSlot);
	}

	public long id() {
		return id;
	}

	public int ownerSlot() {
		return ownerSlot;
	}

	public int cellX() {
		return cellX;
	}

	public int cellY() {
		return cellY;
	}

	public int range() {
		return range;
	}

	public long explodeAt() {
		return explodeAt;
	}

	/** Remote power-up: makes the bomb due now instead of at the end of its fuse. */
	public void detonate(long nowMs) {
		this.explodeAt = Math.min(explodeAt, nowMs);
	}

	/** Kick power-up: moves the bomb one cell and makes it solid for its owner again. */
	public void moveTo(int cellX, int cellY) {
		this.cellX = cellX;
		this.cellY = cellY;
		this.passableSlots.clear();
	}

	public boolean passableBy(int slot) {
		return passableSlots.contains(slot);
	}

	public void removePassable(int slot) {
		passableSlots.remove(slot);
	}

	public Set<Integer> passableSlots() {
		return Set.copyOf(passableSlots);
	}

}
