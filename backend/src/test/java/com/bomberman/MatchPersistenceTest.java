package com.bomberman;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.PlayerOutcome;
import com.bomberman.match.MatchPersistenceService;
import com.bomberman.persistence.entity.PlayerEntity;
import com.bomberman.persistence.repository.MatchRepository;
import com.bomberman.persistence.repository.ParticipationRepository;
import com.bomberman.persistence.repository.PlayerRepository;
import com.bomberman.room.MatchRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-stack persistence and history check against Testcontainers PostgreSQL. Requires Docker;
 * the rest of the suite runs without it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MatchPersistenceTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MatchPersistenceService persistence;

	@Autowired
	private MatchRepository matches;

	@Autowired
	private ParticipationRepository participations;

	@Autowired
	private PlayerRepository players;

	@AfterEach
	void cleanUp() {
		participations.deleteAll();
		matches.deleteAll();
		players.deleteAll();
	}

	@Test
	void savesAMatchAndEveryParticipationExactlyOnce() {
		PlayerEntity ada = player("Ada");
		PlayerEntity bob = player("Bob");
		MatchRecord record = winRecord(ada, bob);

		persistence.saveCompleted(record);
		persistence.saveCompleted(record);

		assertThat(matches.count()).isOne();
		assertThat(participations.count()).isEqualTo(2);
		assertThat(participations.findByMatchId(record.matchId()))
			.extracting(participation -> participation.getResult())
			.containsExactlyInAnyOrder("WINNER", "ELIMINATED");
	}

	@Test
	void historyReturnsNewestFirstWithParticipantsAndDuration() throws Exception {
		PlayerEntity ada = player("Ada");
		PlayerEntity bob = player("Bob");
		MatchRecord older = winRecord(ada, bob, Instant.parse("2026-12-01T18:00:00Z"),
				Instant.parse("2026-12-01T18:01:30Z"));
		MatchRecord newer = winRecord(ada, bob, Instant.parse("2026-12-02T18:00:00Z"),
				Instant.parse("2026-12-02T18:02:00Z"));
		persistence.saveCompleted(older);
		persistence.saveCompleted(newer);

		mockMvc.perform(get("/api/matches"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].matchId").value(newer.matchId().toString()))
			.andExpect(jsonPath("$[0].durationSeconds").value(120))
			.andExpect(jsonPath("$[0].outcome").value("WIN"))
			.andExpect(jsonPath("$[0].winnerNickname").value("Ada"))
			.andExpect(jsonPath("$[0].playerCount").value(2))
			.andExpect(jsonPath("$[0].participants.length()").value(2))
			.andExpect(jsonPath("$[1].matchId").value(older.matchId().toString()));

		mockMvc.perform(get("/api/matches").param("limit", "1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void detailsIncludeCornerSlotLivesAndResult() throws Exception {
		PlayerEntity ada = player("Ada");
		PlayerEntity bob = player("Bob");
		MatchRecord record = winRecord(ada, bob);
		persistence.saveCompleted(record);

		mockMvc.perform(get("/api/matches/{id}", record.matchId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("WIN"))
			.andExpect(jsonPath("$.winner.nickname").value("Ada"))
			.andExpect(jsonPath("$.durationSeconds").value(90))
			.andExpect(jsonPath("$.participants[0].nickname").value("Ada"))
			.andExpect(jsonPath("$.participants[0].slot").value(0))
			.andExpect(jsonPath("$.participants[0].corner").value("TOP_LEFT"))
			.andExpect(jsonPath("$.participants[0].remainingLives").value(2))
			.andExpect(jsonPath("$.participants[0].result").value("WINNER"))
			.andExpect(jsonPath("$.participants[1].slot").value(1))
			.andExpect(jsonPath("$.participants[1].corner").value("BOTTOM_RIGHT"))
			.andExpect(jsonPath("$.participants[1].result").value("ELIMINATED"));
	}

	@Test
	void drawHasNoWinnerAndMarksConnectedFinalPlayersAsDraw() throws Exception {
		PlayerEntity ada = player("Ada");
		PlayerEntity bob = player("Bob");
		UUID matchId = UUID.randomUUID();
		MatchRecord draw = new MatchRecord(matchId, Instant.parse("2026-12-03T18:00:00Z"),
				Instant.parse("2026-12-03T18:00:30Z"), MatchOutcome.DRAW, null,
				List.of(
						new MatchRecord.ParticipantRecord(ada.getId(), "Ada", 0, Corner.TOP_LEFT, 0,
								PlayerOutcome.DRAW),
						new MatchRecord.ParticipantRecord(bob.getId(), "Bob", 1, Corner.BOTTOM_RIGHT, 0,
								PlayerOutcome.DRAW)));
		persistence.saveCompleted(draw);

		mockMvc.perform(get("/api/matches/{id}", matchId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.outcome").value("DRAW"))
			.andExpect(jsonPath("$.winner").doesNotExist())
			.andExpect(jsonPath("$.participants[*].result").value(
					org.hamcrest.Matchers.containsInAnyOrder("DRAW", "DRAW")));
	}

	@Test
	void unknownMatchIsA404WithTheDocumentedCode() throws Exception {
		mockMvc.perform(get("/api/matches/{id}", UUID.randomUUID()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("MATCH_NOT_FOUND"));
	}

	@Test
	void aMalformedMatchIdIsA400() throws Exception {
		mockMvc.perform(get("/api/matches/not-a-uuid"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private PlayerEntity player(String nickname) {
		return players.save(new PlayerEntity(nickname, Instant.parse("2026-12-01T17:00:00Z")));
	}

	private MatchRecord winRecord(PlayerEntity winner, PlayerEntity loser) {
		return winRecord(winner, loser, Instant.parse("2026-12-01T18:00:00Z"),
				Instant.parse("2026-12-01T18:01:30Z"));
	}

	private MatchRecord winRecord(PlayerEntity winner, PlayerEntity loser, Instant startedAt,
			Instant endedAt) {
		return new MatchRecord(UUID.randomUUID(), startedAt, endedAt, MatchOutcome.WIN, winner.getId(),
				List.of(
						new MatchRecord.ParticipantRecord(winner.getId(), winner.getNickname(), 0,
								Corner.TOP_LEFT, 2, PlayerOutcome.WINNER),
						new MatchRecord.ParticipantRecord(loser.getId(), loser.getNickname(), 1,
								Corner.BOTTOM_RIGHT, 0, PlayerOutcome.ELIMINATED)));
	}

}
