package com.bomberman.match;

import com.bomberman.match.dto.MatchDetailsDto;
import com.bomberman.match.dto.MatchSummaryDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

	private final MatchService matches;

	public MatchController(MatchService matches) {
		this.matches = matches;
	}

	@GetMapping
	public List<MatchSummaryDto> latest(@RequestParam(defaultValue = "20") int limit) {
		return matches.latest(limit);
	}

	@GetMapping("/{matchId}")
	public MatchDetailsDto details(@PathVariable UUID matchId) {
		return matches.details(matchId);
	}

}
