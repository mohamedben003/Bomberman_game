package com.bomberman.ws;

import com.bomberman.common.ValidationLimits;
import com.bomberman.game.model.Direction;
import com.bomberman.room.ActionStatus;
import com.bomberman.room.MatchAction;
import com.bomberman.room.NicknameTakenException;
import com.bomberman.room.RoomClosedException;
import com.bomberman.room.RoomFullException;
import com.bomberman.room.RoomNotFoundException;
import com.bomberman.room.RoomService;
import com.bomberman.room.RoomSnapshot;
import com.bomberman.session.GuestSession;
import com.bomberman.session.SessionService;
import com.bomberman.ws.WsSessionRegistry.ClientConnection;
import com.bomberman.ws.dto.ChatPayload;
import com.bomberman.ws.dto.ErrorPayload;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Native JSON WebSocket endpoint at {@code /ws}.
 *
 * <p>The first message must be {@code JOIN} within five seconds. After that the socket is bound to
 * one guest session and one room: chat is room-scoped, movement and bombs are intentions resolved
 * by the socket's own slot, and no client ever supplies a player id, position, life or result.</p>
 */
@Component
public class GameWebSocketHandler extends TextWebSocketHandler {

	private static final Logger log = LoggerFactory.getLogger(GameWebSocketHandler.class);
	private static final int SEND_TIME_LIMIT_MS = 5_000;
	private static final int SEND_BUFFER_BYTES = 512 * 1024;
	private static final int JOIN_TIMEOUT_SECONDS = 5;
	private static final int MAX_BAD_MESSAGES = 10;
	private static final CloseStatus POLICY_CLOSE = new CloseStatus(1008, "Policy violation");

	private final JsonMapper jsonMapper;
	private final WsSessionRegistry registry;
	private final WsSender sender;
	private final SessionService sessions;
	private final RoomService rooms;
	private final ChatRateLimiter chatRateLimiter;
	private final Clock clock;
	private final ScheduledExecutorService timeouts = Executors.newSingleThreadScheduledExecutor(runnable -> {
		Thread thread = new Thread(runnable, "ws-join-timeout");
		thread.setDaemon(true);
		return thread;
	});

	public GameWebSocketHandler(JsonMapper jsonMapper, WsSessionRegistry registry, WsSender sender,
			SessionService sessions, RoomService rooms, ChatRateLimiter chatRateLimiter, Clock clock) {
		this.jsonMapper = jsonMapper;
		this.registry = registry;
		this.sender = sender;
		this.sessions = sessions;
		this.rooms = rooms;
		this.chatRateLimiter = chatRateLimiter;
		this.clock = clock;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		session.setTextMessageSizeLimit(ValidationLimits.MAX_WS_MESSAGE_BYTES);
		session.setBinaryMessageSizeLimit(ValidationLimits.MAX_WS_MESSAGE_BYTES);
		ClientConnection connection = registry.add(
				new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES));
		connection.joinTimeout(timeouts.schedule(() -> onJoinTimeout(connection),
				JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS));
		log.debug("WebSocket opened: {}", session.getId());
	}

	private void onJoinTimeout(ClientConnection connection) {
		if (connection.guest() != null || !connection.session().isOpen()) {
			return;
		}
		sender.send(connection.session(), WsMessage.of("ERROR",
				new ErrorPayload("INVALID_SESSION", "JOIN is required within 5 seconds.", true)));
		close(connection.session(), POLICY_CLOSE);
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		ClientConnection connection = registry.get(session.getId()).orElse(null);
		if (connection == null) {
			return;
		}
		if (!connection.allowMessage(clock.millis())) {
			sendError(session, "RATE_LIMITED", "Too many messages.", false);
			return;
		}

		JsonNode root;
		try {
			root = jsonMapper.readTree(message.getPayload());
		}
		catch (JacksonException exception) {
			badMessage(session, connection, "INVALID_MESSAGE", "Malformed JSON.");
			return;
		}
		if (root == null || !root.isObject()) {
			badMessage(session, connection, "INVALID_MESSAGE", "A message must be a JSON object.");
			return;
		}
		JsonNode typeNode = root.get("type");
		if (typeNode == null || !typeNode.isTextual()) {
			badMessage(session, connection, "INVALID_MESSAGE", "A message must have a textual type.");
			return;
		}
		JsonNode data = root.get("data");
		if (data != null && !data.isNull() && !data.isObject()) {
			badMessage(session, connection, "INVALID_MESSAGE", "The data field must be an object.");
			return;
		}

		String type = typeNode.asText();
		if (connection.guest() == null) {
			if (!"JOIN".equals(type)) {
				badMessage(session, connection, "INVALID_MESSAGE", "The first message must be JOIN.");
				return;
			}
			handleJoin(session, connection, data);
			return;
		}

		switch (type) {
			case "JOIN" -> sendError(session, "ALREADY_IN_ROOM", "You are already in a room.", false);
			case "CHAT" -> handleChat(session, connection, data);
			case "MOVE" -> handleMove(session, connection, data);
			case "STOP" -> handleAction(session, connection, MatchAction.Kind.STOP, null);
			case "PLACE_BOMB" -> handleAction(session, connection, MatchAction.Kind.PLACE_BOMB, null);
			case "LOCK_ROOM" -> handleLockRoom(session, connection, data);
			case "PAUSE_TIMER" -> handleHostAction(session, connection, "PAUSE_TIMER");
			case "RESUME_TIMER" -> handleHostAction(session, connection, "RESUME_TIMER");
			case "START_NOW" -> handleHostAction(session, connection, "START_NOW");
			case "BACK_TO_ROOM" -> handleBackToRoom(session, connection);
			default -> badMessage(session, connection, "UNKNOWN_TYPE", "Unsupported message type: " + type);
		}
	}

	private void handleJoin(WebSocketSession session, ClientConnection connection, JsonNode data) {
		synchronized (connection) {
			if (connection.guest() != null) {
				sendError(session, "ALREADY_IN_ROOM", "You are already in a room.", false);
				return;
			}

			UUID sessionId = readUuid(data, "sessionId");
			if (sessionId == null) {
				sendErrorAndClose(session, "INVALID_SESSION", "Missing or malformed session id.");
				return;
			}

			GuestSession guest = sessions.find(sessionId).orElse(null);
			if (guest == null) {
				sendErrorAndClose(session, "INVALID_SESSION", "Unknown or expired session.");
				return;
			}
			if (registry.isSessionOwned(sessionId)) {
				sendError(session, "ALREADY_IN_ROOM", "This session is already connected.", false);
				return;
			}

			String roomCode = null;
			boolean solo = false;
			if (data != null) {
				JsonNode codeNode = data.get("roomCode");
				if (codeNode != null && codeNode.isTextual()) {
					roomCode = codeNode.asText();
				}
				JsonNode soloNode = data.get("solo");
				if (soloNode != null && soloNode.isBoolean()) {
					solo = soloNode.asBoolean();
				}
			}

			RoomSnapshot snapshot;
			try {
				snapshot = solo ? rooms.joinSolo(guest) : rooms.join(guest, roomCode);
			}
			catch (NicknameTakenException exception) {
				sendErrorAndClose(session, "NICKNAME_TAKEN", "That nickname is already used in this room.");
				return;
			}
			catch (RoomNotFoundException exception) {
				sendErrorAndClose(session, "ROOM_NOT_FOUND", "No room has this code.");
				return;
			}
			catch (RoomClosedException exception) {
				sendErrorAndClose(session, "ROOM_CLOSED", "That room is not accepting players.");
				return;
			}
			catch (RoomFullException exception) {
				sendError(session, "ROOM_FULL", "The room is full. Please retry.", false);
				return;
			}

			if (!registry.bind(session.getId(), guest, snapshot.id())) {
				rooms.leave(snapshot.id(), guest.playerId());
				sendError(session, "ALREADY_IN_ROOM", "This session is already connected.", false);
				return;
			}
			if (solo) {
				// Solo room: ROOM_STATE, then MATCH_START and tick 0 right away.
				rooms.startNow(snapshot.id(), guest.playerId());
			} else {
				rooms.announceJoin(snapshot.id(), guest.nickname());
			}
		}
	}

	private void handleChat(WebSocketSession session, ClientConnection connection, JsonNode data) {
		String rawText = null;
		if (data != null) {
			JsonNode textNode = data.get("text");
			if (textNode != null && textNode.isTextual()) {
				rawText = textNode.asText();
			}
		}

		String text = sanitizeChat(rawText);
		if (text == null) {
			sendError(session, "CHAT_INVALID", "Chat messages must be 1 to 300 characters.", false);
			return;
		}

		GuestSession guest = connection.guest();
		if (!chatRateLimiter.allow(guest.playerId())) {
			sendError(session, "RATE_LIMITED", "Too many chat messages.", false);
			return;
		}
		ChatPayload payload = new ChatPayload(UUID.randomUUID(),
				new ChatPayload.ChatAuthor(guest.playerId(), guest.nickname()), text,
				clock.instant().toString(), false);
		sender.broadcast(connection.roomId(), WsMessage.of("CHAT", payload));
	}

	private void handleMove(WebSocketSession session, ClientConnection connection, JsonNode data) {
		String rawDirection = null;
		if (data != null) {
			JsonNode node = data.get("direction");
			if (node != null && node.isTextual()) {
				rawDirection = node.asText();
			}
		}
		Direction direction = Direction.fromWire(rawDirection);
		if (direction == null) {
			badMessage(session, connection, "INVALID_MESSAGE", "direction must be UP, DOWN, LEFT or RIGHT.");
			return;
		}
		handleAction(session, connection, MatchAction.Kind.MOVE, direction);
	}

	private void handleAction(WebSocketSession session, ClientConnection connection, MatchAction.Kind kind,
			Direction direction) {
		GuestSession guest = connection.guest();
		ActionStatus status = rooms.act(connection.roomId(), guest.playerId(), kind, direction);
		sendActionStatus(session, status);
	}

	private void handleHostAction(WebSocketSession session, ClientConnection connection, String action) {
		GuestSession guest = connection.guest();
		String roomId = connection.roomId();
		ActionStatus status = switch (action) {
			case "PAUSE_TIMER" -> rooms.pauseTimer(roomId, guest.playerId());
			case "RESUME_TIMER" -> rooms.resumeTimer(roomId, guest.playerId());
			default -> rooms.startNow(roomId, guest.playerId());
		};
		sendActionStatus(session, status);
	}

	private void handleLockRoom(WebSocketSession session, ClientConnection connection, JsonNode data) {
		JsonNode node = data == null ? null : data.get("locked");
		if (node == null || !node.isBoolean()) {
			badMessage(session, connection, "INVALID_MESSAGE", "locked must be a boolean.");
			return;
		}
		GuestSession guest = connection.guest();
		ActionStatus status = rooms.setLocked(connection.roomId(), guest.playerId(), node.asBoolean());
		sendActionStatus(session, status);
	}

	private void handleBackToRoom(WebSocketSession session, ClientConnection connection) {
		GuestSession guest = connection.guest();
		ActionStatus status = rooms.backToRoom(connection.roomId(), guest.playerId());
		sendActionStatus(session, status);
	}

	private void sendActionStatus(WebSocketSession session, ActionStatus status) {
		switch (status) {
			case OK -> {
			}
			case NOT_PLAYING -> sendError(session, "NOT_PLAYING", "The match is not playing.", false);
			case NOT_ALIVE -> sendError(session, "NOT_ALIVE", "Eliminated players cannot act.", false);
			case MATCH_FINISHED -> sendError(session, "MATCH_FINISHED", "The match is over.", false);
			case INVALID -> sendError(session, "INVALID_MESSAGE", "Invalid action.", false);
			case NOT_HOST -> sendError(session, "NOT_HOST", "Only the host can do that.", false);
			case NOT_ENOUGH_PLAYERS -> sendError(session, "NOT_ENOUGH_PLAYERS",
					"At least two players are needed.", false);
		}
	}

	private void badMessage(WebSocketSession session, ClientConnection connection, String code, String message) {
		sendError(session, code, message, false);
		if (connection.recordBadMessage() >= MAX_BAD_MESSAGES) {
			sendError(session, "INVALID_MESSAGE", "Too many invalid messages.", true);
			close(session, POLICY_CLOSE);
		}
	}

	private void sendError(WebSocketSession session, String code, String message, boolean fatal) {
		WebSocketSession target = registry.get(session.getId())
			.map(ClientConnection::session)
			.orElse(session);
		sender.send(target, WsMessage.of("ERROR", new ErrorPayload(code, message, fatal)));
	}

	private void sendErrorAndClose(WebSocketSession session, String code, String message) {
		sendError(session, code, message, true);
		WebSocketSession target = registry.get(session.getId())
			.map(ClientConnection::session)
			.orElse(session);
		close(target, POLICY_CLOSE);
	}

	@Override
	protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
		close(session, new CloseStatus(1003, "Binary frames are not supported."));
	}

	@Override
	protected void handlePongMessage(WebSocketSession session, PongMessage message) {
		registry.get(session.getId()).ifPresent(connection -> connection.touchPong(clock.millis()));
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) {
		log.debug("WebSocket transport error on {}: {}", session.getId(), exception.getMessage());
		cleanup(session.getId());
		if (session.isOpen()) {
			close(session, CloseStatus.SERVER_ERROR);
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		cleanup(session.getId());
	}

	private void cleanup(String webSocketId) {
		ClientConnection connection = registry.remove(webSocketId);
		if (connection == null) {
			return;
		}
		connection.cancelJoinTimeout();
		if (connection.guest() == null) {
			return;
		}
		GuestSession guest = connection.guest();
		chatRateLimiter.forget(guest.playerId());
		sessions.remove(guest.sessionId());
		rooms.leave(connection.roomId(), guest.playerId());
		log.debug("WebSocket {} closed; {} left room {}", webSocketId, guest.nickname(),
				connection.roomId());
	}

	private void close(WebSocketSession session, CloseStatus status) {
		try {
			if (session.isOpen()) {
				session.close(status);
			}
		}
		catch (IOException exception) {
			log.debug("Could not close WebSocket {}: {}", session.getId(), exception.getMessage());
		}
	}

	static String sanitizeChat(String raw) {
		if (raw == null) {
			return null;
		}
		String trimmed = raw.strip();
		if (trimmed.length() > ValidationLimits.CHAT_MAX_LEN) {
			return null;
		}
		String sanitized = trimmed.replaceAll("\\p{Cntrl}", "").strip();
		return sanitized.isEmpty() ? null : sanitized;
	}

	private static UUID readUuid(JsonNode data, String field) {
		if (data == null) {
			return null;
		}
		JsonNode node = data.get(field);
		if (node == null || !node.isTextual()) {
			return null;
		}
		try {
			return UUID.fromString(node.asText());
		}
		catch (IllegalArgumentException exception) {
			return null;
		}
	}

	@PreDestroy
	void shutdown() {
		timeouts.shutdownNow();
	}

}
