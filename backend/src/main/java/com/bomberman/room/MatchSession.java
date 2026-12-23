package com.bomberman.room;

import com.bomberman.game.BotBrain;
import com.bomberman.game.GameEngine;
import com.bomberman.game.model.MatchResult;
import com.bomberman.game.model.Participant;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

/** Live match state for one room. Never persisted; only the completed result is. */
public final class MatchSession {

	private static final int MAX_QUEUED_ACTIONS = 64;

	private final UUID matchId;
	private final Instant startedAt;
	private final GameEngine engine;
	private final List<Participant> participants;
	private final Deque<MatchAction> pendingActions = new ArrayDeque<>();
	private final List<BotBrain> bots;
	private boolean started;
	private boolean finished;
	private MatchResult result;

	public MatchSession(UUID matchId, Instant startedAt, GameEngine engine, List<Participant> participants) {
		this.matchId = matchId;
		this.startedAt = startedAt;
		this.engine = engine;
		this.participants = List.copyOf(participants);
		this.bots = participants.stream()
			.filter(Participant::bot)
			.map(participant -> new BotBrain(participant.slot()))
			.toList();
	}

	public UUID matchId() {
		return matchId;
	}

	public Instant startedAt() {
		return startedAt;
	}

	public GameEngine engine() {
		return engine;
	}

	public List<Participant> participants() {
		return participants;
	}

	public Participant participant(UUID playerId) {
		for (Participant participant : participants) {
			if (participant.playerId().equals(playerId)) {
				return participant;
			}
		}
		return null;
	}

	public void enqueue(MatchAction action) {
		if (pendingActions.size() < MAX_QUEUED_ACTIONS) {
			pendingActions.add(action);
		}
	}

	/** Drains intentions in arrival order. Returns whether any tile changed. */
	public boolean applyPending() {
		boolean tilesChanged = false;
		while (!pendingActions.isEmpty()) {
			MatchAction action = pendingActions.poll();
			switch (action.kind()) {
				case MOVE -> engine.setDirection(action.slot(), action.direction());
				case STOP -> engine.stop(action.slot());
				case PLACE_BOMB -> tilesChanged |= engine.placeBomb(action.slot());
			}
		}
		return tilesChanged;
	}

	/** Lets every bot choose its intention for the next step. Runs under the room lock. */
	public void applyBots() {
		for (BotBrain bot : bots) {
			bot.think(engine);
		}
	}

	/** True once MATCH_START and the tick 0 snapshot have been sent; ticking waits for it. */
	public boolean started() {
		return started;
	}

	public void start() {
		this.started = true;
	}

	public boolean finished() {
		return finished;
	}

	public void finish(MatchResult result) {
		this.finished = true;
		this.result = result;
	}

	public MatchResult result() {
		return result;
	}

}
