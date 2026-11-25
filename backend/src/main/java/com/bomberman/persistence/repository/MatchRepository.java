package com.bomberman.persistence.repository;

import com.bomberman.persistence.entity.MatchEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MatchRepository extends JpaRepository<MatchEntity, UUID> {

	@EntityGraph(attributePaths = { "participations", "participations.player", "winner" })
	List<MatchEntity> findTop20ByOrderByEndedAtDesc();

	@Override
	@EntityGraph(attributePaths = { "participations", "participations.player", "winner" })
	Optional<MatchEntity> findById(UUID id);

}
