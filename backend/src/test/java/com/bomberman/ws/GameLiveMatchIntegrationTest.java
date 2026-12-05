package com.bomberman.ws;

import com.bomberman.TestcontainersConfiguration;
import com.bomberman.session.SessionService;
import com.bomberman.session.dto.SessionResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Four real WebSocket clients play a full match: countdown, MATCH_START, a move, a bomb, then
 * three disconnects produce one winner. The result must be readable through REST immediately,
 * which proves the transaction commits before MATCH_END. Requires Docker for PostgreSQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class GameLiveMatchIntegrationTest {

	private static final Duration MATCH_START_TIMEOUT = Duration.ofSeconds(18);
	private static final Duration EVENT_TIMEOUT = Duration.ofSeconds(8);

	@LocalServerPort
	private int port;

	@Autowired
	private SessionService sessions;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private MockMvc mockMvc;

	private final List<Client> clients = new ArrayList<>();

	@AfterEach
	void closeClients() {
		clients.forEach(Client::close);
	}

	@Test
	@Timeout(60)
	void fourPlayersStartTogetherMoveBombAndProduceOnePersistedWinner() throws Exception {
		SessionResponse ada = sessions.create("Ada");
		SessionResponse bob = sessions.create("Bob");
		SessionResponse cy = sessions.create("Cy");
		SessionResponse dee = sessions.create("Dee");
		Client clientA = connect();
		Client clientB = connect();
		Client clientC = connect();
		Client clientD = connect();

		clientA.join(ada.sessionId());
		clientB.join(bob.sessionId());
		clientC.join(cy.sessionId());
		clientD.join(dee.sessionId());

		JsonNode start = clientA.await(message -> "MATCH_START".equals(type(message)),
				MATCH_START_TIMEOUT);
		String matchId = start.at("/data/matchId").asText();
		assertThat(start.at("/data/players").size()).isEqualTo(4);
		assertThat(start.at("/data/tiles").size()).isEqualTo(15 * 13);
		assertThat(start.at("/data/config/serverTickMs").asInt()).isEqualTo(33);
		int adaSlot = start.at("/data/you/slot").asInt();
		JsonNode firstSnapshot = clientA.await(message -> "SNAPSHOT".equals(type(message)),
				EVENT_TIMEOUT);
		assertThat(firstSnapshot.at("/data/tick").asInt()).isZero();

		clientA.send("""
				{"type":"MOVE","data":{"direction":"RIGHT"}}""");
		JsonNode moved = clientA.await(message -> "SNAPSHOT".equals(type(message))
				&& slotX(message, adaSlot) > 1.5, EVENT_TIMEOUT);
		assertThat(slotX(moved, adaSlot)).isGreaterThan(1.5);

		clientA.send("""
				{"type":"STOP","data":{}}""");
		clientA.send("""
				{"type":"PLACE_BOMB","data":{}}""");
		assertThat(clientA.await(message -> "TILES".equals(type(message))
				&& containsTile(message, 3), EVENT_TIMEOUT)).isNotNull();
		assertThat(clientA.await(message -> "TILES".equals(type(message))
				&& containsTile(message, 4), Duration.ofSeconds(6))).isNotNull();

		clientB.close();
		clientC.close();
		clientD.close();

		JsonNode end = clientA.await(message -> "MATCH_END".equals(type(message)), EVENT_TIMEOUT);
		assertThat(end.at("/data/outcome").asText()).isEqualTo("WIN");
		assertThat(end.at("/data/winner/nickname").asText()).isEqualTo("Ada");
		assertThat(end.at("/data/players").size()).isEqualTo(4);
		assertThat(end.at("/data/durationSeconds").asLong()).isGreaterThanOrEqualTo(0);

		mockMvc.perform(get("/api/matches/{id}", matchId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.matchId").value(matchId))
			.andExpect(jsonPath("$.outcome").value("WIN"))
			.andExpect(jsonPath("$.winner.nickname").value("Ada"))
			.andExpect(jsonPath("$.participants.length()").value(4));

		Thread.sleep(300);
		assertThat(clientA.count(message -> "MATCH_END".equals(type(message)))).isOne();
	}

	@Test
	@Timeout(20)
	void aSocketThatNeverJoinsIsClosedWithAFatalError() throws Exception {
		Client client = connect();

		JsonNode error = client.await(message -> "ERROR".equals(type(message)), Duration.ofSeconds(7));
		assertThat(error.at("/data/code").asText()).isEqualTo("INVALID_SESSION");
		assertThat(error.at("/data/fatal").asBoolean()).isTrue();
		assertThat(client.awaitClosed(EVENT_TIMEOUT)).isEqualTo(1008);
	}

	@Test
	@Timeout(30)
	void chatIsRateLimitedPerPlayer() throws Exception {
		SessionResponse ada = sessions.create("Ada");
		SessionResponse bob = sessions.create("Bob");
		Client clientA = connect();
		Client clientB = connect();
		clientA.join(ada.sessionId());
		clientB.join(bob.sessionId());

		for (int i = 0; i < 6; i++) {
			clientA.send("""
					{"type":"CHAT","data":{"text":"spam %d"}}""".formatted(i));
		}

		JsonNode error = clientA.await(message -> "ERROR".equals(type(message))
				&& "RATE_LIMITED".equals(message.at("/data/code").asText()), EVENT_TIMEOUT);
		assertThat(error.at("/data/code").asText()).isEqualTo("RATE_LIMITED");
		assertThat(clientA.count(message -> "CHAT".equals(type(message))
				&& !message.at("/data/system").asBoolean())).isLessThanOrEqualTo(5);
	}

	@Test
	@Timeout(30)
	void tenMalformedFramesCloseTheSocketWith1008() throws Exception {
		SessionResponse ada = sessions.create("Ada");
		Client client = connect();
		client.join(ada.sessionId());
		client.await(message -> "ROOM_STATE".equals(type(message)), EVENT_TIMEOUT);

		for (int i = 0; i < 10; i++) {
			client.send("{not json");
		}

		assertThat(client.awaitClosed(EVENT_TIMEOUT)).isEqualTo(1008);
	}

	private Client connect() throws Exception {
		Client client = new Client();
		clients.add(client);
		client.open();
		return client;
	}

	private static String type(JsonNode message) {
		return message.path("type").asText();
	}

	private static double slotX(JsonNode message, int slot) {
		for (JsonNode player : message.at("/data/players")) {
			if (player.at("/slot").asInt() == slot) {
				return player.at("/x").asDouble();
			}
		}
		return -1;
	}

	private static boolean containsTile(JsonNode message, int code) {
		for (JsonNode tile : message.at("/data/tiles")) {
			if (tile.asInt() == code) {
				return true;
			}
		}
		return false;
	}

	private final class Client extends TextWebSocketHandler {

		private final BlockingQueue<JsonNode> incoming = new LinkedBlockingQueue<>();
		private final List<JsonNode> seen = new ArrayList<>();
		private volatile CloseStatus closeStatus;
		private WebSocketSession session;

		void open() throws Exception {
			session = new StandardWebSocketClient()
				.execute(this, "ws://localhost:" + port + "/ws")
				.get(10, TimeUnit.SECONDS);
		}

		@Override
		protected void handleTextMessage(WebSocketSession session, TextMessage message) {
			incoming.add(jsonMapper.readTree(message.getPayload()));
		}

		@Override
		public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
			closeStatus = status;
		}

		void send(String json) throws Exception {
			session.sendMessage(new TextMessage(json));
		}

		void join(java.util.UUID sessionId) throws Exception {
			send("""
					{"type":"JOIN","data":{"sessionId":"%s"}}""".formatted(sessionId));
		}

		JsonNode await(Predicate<JsonNode> predicate, Duration timeout) throws InterruptedException {
			long deadline = System.nanoTime() + timeout.toNanos();
			while (true) {
				for (JsonNode message : seen) {
					if (predicate.test(message)) {
						return message;
					}
				}
				long remainingNanos = deadline - System.nanoTime();
				if (remainingNanos <= 0) {
					throw new AssertionError("Timed out; received: " + seen);
				}
				JsonNode message = incoming.poll(Math.min(remainingNanos, TimeUnit.MILLISECONDS.toNanos(50)),
						TimeUnit.NANOSECONDS);
				if (message != null) {
					seen.add(message);
				}
			}
		}

		long count(Predicate<JsonNode> predicate) {
			try {
				JsonNode message;
				while ((message = incoming.poll(10, TimeUnit.MILLISECONDS)) != null) {
					seen.add(message);
				}
			}
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			}
			return seen.stream().filter(predicate).count();
		}

		int awaitClosed(Duration timeout) throws InterruptedException {
			long deadline = System.nanoTime() + timeout.toNanos();
			while (closeStatus == null && System.nanoTime() < deadline) {
				Thread.sleep(20);
			}
			assertThat(closeStatus).as("socket should be closed").isNotNull();
			return closeStatus.getCode();
		}

		void close() {
			try {
				if (session != null && session.isOpen()) {
					session.close();
				}
			}
			catch (Exception ignored) {
				// test cleanup
			}
		}

	}

}
