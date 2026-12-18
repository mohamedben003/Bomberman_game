package com.bomberman.match;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.PlayerOutcome;
import com.bomberman.match.dto.MatchDetailsDto;
import com.bomberman.match.dto.MatchSummaryDto;
import com.bomberman.match.dto.ParticipantDto;
import com.bomberman.persistence.entity.MatchEntity;
import com.bomberman.persistence.entity.ParticipationEntity;
import com.bomberman.persistence.repository.MatchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Read side of match history. Entities never leave this service. */
@Service
@Transactional(readOnly = true)
public class MatchService {

	private final MatchRepository matches;

	public MatchService(MatchRepository matches) {
		this.matches = matches;
	}

	public List<MatchSummaryDto> latest(int limit) {
		int capped = Math.max(1, Math.min(20, limit));
		return matches.findTop20ByOrderByEndedAtDesc()
			.stream()
			.limit(capped)
			.map(this::summary)
			.toList();
	}

	public MatchDetailsDto details(UUID matchId) {
		MatchEntity match = matches.findById(matchId)
			.orElseThrow(() -> new MatchNotFoundException("Unknown match: " + matchId));
		return details(match);
	}

	private MatchSummaryDto summary(MatchEntity match) {
		List<MatchSummaryDto.SummaryParticipant> participants = match.getParticipations()
			.stream()
			.sorted(Comparator.comparing(participation -> slotOf(participation.getCorner())))
			.map(participation -> new MatchSummaryDto.SummaryParticipant(
					participation.getPlayer().getId(), participation.getPlayer().getNickname(),
					PlayerOutcome.valueOf(participation.getResult())))
			.toList();
		return new MatchSummaryDto(match.getId(), match.getStartedAt(), match.getEndedAt(),
				duration(match), MatchOutcome.valueOf(match.getOutcome()),
				match.getWinner() == null ? null : match.getWinner().getNickname(), participants.size(),
				participants);
	}

	private MatchDetailsDto details(MatchEntity match) {
		List<ParticipantDto> participants = match.getParticipations()
			.stream()
			.sorted(Comparator.comparing(participation -> slotOf(participation.getCorner())))
			.map(this::participant)
			.toList();
		MatchDetailsDto.Winner winner = match.getWinner() == null ? null
				: new MatchDetailsDto.Winner(match.getWinner().getId(), match.getWinner().getNickname());
		return new MatchDetailsDto(match.getId(), match.getStartedAt(), match.getEndedAt(), duration(match),
				MatchOutcome.valueOf(match.getOutcome()), winner, participants);
	}

	private ParticipantDto participant(ParticipationEntity participation) {
		return new ParticipantDto(participation.getPlayer().getId(), participation.getPlayer().getNickname(),
				slotOf(participation.getCorner()), Corner.valueOf(participation.getCorner()),
				participation.getRemainingLives(), PlayerOutcome.valueOf(participation.getResult()));
	}

	/** Slots are compacted join order, and corners follow the documented slot mapping. */
	private static int slotOf(String corner) {
		return switch (corner) {
			case "TOP_LEFT" -> 0;
			case "BOTTOM_RIGHT" -> 1;
			case "TOP_RIGHT" -> 2;
			case "BOTTOM_LEFT" -> 3;
			default -> throw new IllegalStateException("Unknown corner: " + corner);
		};
	}

	private static long duration(MatchEntity match) {
		return Math.max(0, Duration.between(match.getStartedAt(), match.getEndedAt()).toSeconds());
	}

}
