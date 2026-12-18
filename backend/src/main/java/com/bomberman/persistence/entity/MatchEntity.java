package com.bomberman.persistence.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Completed match row. The id is generated at match start and saved exactly once. */
@Entity
@Table(name = "matches")
public class MatchEntity {

	@Id
	private UUID id;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	@Column(name = "ended_at", nullable = false)
	private Instant endedAt;

	@Column(nullable = false, length = 16)
	private String outcome;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "winner_player_id")
	private PlayerEntity winner;

	@OneToMany(mappedBy = "match", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<ParticipationEntity> participations = new ArrayList<>();

	protected MatchEntity() {
		// for JPA
	}

	public MatchEntity(UUID id, Instant startedAt, Instant endedAt, String outcome, PlayerEntity winner) {
		this.id = id;
		this.startedAt = startedAt;
		this.endedAt = endedAt;
		this.outcome = outcome;
		this.winner = winner;
	}

	public UUID getId() {
		return id;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getEndedAt() {
		return endedAt;
	}

	public String getOutcome() {
		return outcome;
	}

	public PlayerEntity getWinner() {
		return winner;
	}

	public List<ParticipationEntity> getParticipations() {
		return participations;
	}

	public void addParticipation(ParticipationEntity participation) {
		participations.add(participation);
	}

}
