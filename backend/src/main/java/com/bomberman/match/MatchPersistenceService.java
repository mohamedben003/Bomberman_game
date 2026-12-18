package com.bomberman.match;

import com.bomberman.persistence.entity.MatchEntity;
import com.bomberman.persistence.entity.ParticipationEntity;
import com.bomberman.persistence.entity.PlayerEntity;
import com.bomberman.persistence.repository.MatchRepository;
import com.bomberman.persistence.repository.PlayerRepository;
import com.bomberman.room.MatchRecord;
import com.bomberman.room.event.MatchCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Listens for the latched completion and writes the match and every participation in a single
 * transaction. The listener is synchronous, so the room publishes MATCH_END only after this
 * returns. A repeated completion is harmless: the id already exists and is skipped.
 */
@Service
public class MatchPersistenceService {

	private static final Logger log = LoggerFactory.getLogger(MatchPersistenceService.class);

	private final MatchRepository matches;
	private final PlayerRepository players;

	public MatchPersistenceService(MatchRepository matches, PlayerRepository players) {
		this.matches = matches;
		this.players = players;
	}

	@EventListener
	public void onMatchCompleted(MatchCompletedEvent event) {
		try {
			saveCompleted(event.record());
		}
		catch (RuntimeException exception) {
			// The room is already finished; keep it playable for the remaining clients and make
			// the persistence failure visible instead of hanging the match.
			log.error("Could not persist completed match {}", event.record().matchId(), exception);
		}
	}

	@Transactional
	public void saveCompleted(MatchRecord record) {
		if (matches.existsById(record.matchId())) {
			return;
		}
		PlayerEntity winner = record.winnerPlayerId() == null ? null
				: players.findById(record.winnerPlayerId()).orElse(null);
		MatchEntity match = new MatchEntity(record.matchId(), record.startedAt(), record.endedAt(),
				record.outcome().name(), winner);
		for (MatchRecord.ParticipantRecord participant : record.participants()) {
			PlayerEntity player = players.findById(participant.playerId())
				.orElseThrow(() -> new IllegalStateException(
						"Missing player row for " + participant.playerId()));
			match.addParticipation(new ParticipationEntity(match, player, participant.corner().name(),
					participant.remainingLives(), participant.result().name()));
		}
		matches.save(match);
	}

}
