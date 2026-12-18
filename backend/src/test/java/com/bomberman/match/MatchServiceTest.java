package com.bomberman.match;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.PlayerOutcome;
import com.bomberman.match.dto.MatchDetailsDto;
import com.bomberman.match.dto.MatchSummaryDto;
import com.bomberman.persistence.entity.MatchEntity;
import com.bomberman.persistence.entity.ParticipationEntity;
import com.bomberman.persistence.entity.PlayerEntity;
import com.bomberman.persistence.repository.MatchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MatchServiceTest {

	private final MatchRepository matches = mock(MatchRepository.class);
	private final MatchService service = new MatchService(matches);

	private PlayerEntity ada;

	@BeforeEach
	void setUp() {
		ada = mock(PlayerEntity.class);
		when(ada.getId()).thenReturn(UUID.randomUUID());
		when(ada.getNickname()).thenReturn("Ada");
	}

	@Test
	void capsTheHistoryAtTwentyRowsAndMapsTheSummary() {
		List<MatchEntity> stored = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			stored.add(win(Instant.parse("2026-12-01T18:00:00Z").plusSeconds(i * 300L)));
		}
		when(matches.findTop20ByOrderByEndedAtDesc()).thenReturn(stored);

		List<MatchSummaryDto> latest = service.latest(100);

		assertThat(latest).hasSize(20);
		MatchSummaryDto first = latest.getFirst();
		assertThat(first.outcome()).isEqualTo(MatchOutcome.WIN);
		assertThat(first.winnerNickname()).isEqualTo("Ada");
		assertThat(first.durationSeconds()).isEqualTo(90);
		assertThat(first.playerCount()).isOne();
		assertThat(first.participants()).extracting(MatchSummaryDto.SummaryParticipant::result)
			.containsExactly(PlayerOutcome.WINNER);
	}

	@Test
	void limitBelowOneStillReturnsOneRow() {
		when(matches.findTop20ByOrderByEndedAtDesc()).thenReturn(List.of(win(Instant.now())));

		assertThat(service.latest(0)).hasSize(1);
	}

	@Test
	void anEmptyHistoryStaysEmpty() {
		when(matches.findTop20ByOrderByEndedAtDesc()).thenReturn(List.of());

		assertThat(service.latest(20)).isEmpty();
	}

	@Test
	void detailsRecoverSlotFromCornerAndExposeTheWinner() {
		MatchEntity match = win(Instant.parse("2026-12-01T18:00:00Z"));
		when(matches.findById(match.getId())).thenReturn(Optional.of(match));

		MatchDetailsDto details = service.details(match.getId());

		assertThat(details.winner().nickname()).isEqualTo("Ada");
		assertThat(details.participants()).hasSize(1);
		assertThat(details.participants().getFirst().corner()).isEqualTo(Corner.TOP_LEFT);
		assertThat(details.participants().getFirst().slot()).isZero();
		assertThat(details.participants().getFirst().remainingLives()).isEqualTo(2);
		assertThat(details.participants().getFirst().result()).isEqualTo(PlayerOutcome.WINNER);
	}

	@Test
	void anUnknownMatchThrowsTheMappedException() {
		UUID unknown = UUID.randomUUID();
		when(matches.findById(any())).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.details(unknown))
			.isInstanceOf(MatchNotFoundException.class)
			.hasMessageContaining(unknown.toString());
	}

	private MatchEntity win(Instant startedAt) {
		UUID matchId = UUID.randomUUID();
		MatchEntity match = new MatchEntity(matchId, startedAt, startedAt.plusSeconds(90), "WIN", ada);
		match.addParticipation(new ParticipationEntity(match, ada, "TOP_LEFT", 2, "WINNER"));
		return match;
	}

}
