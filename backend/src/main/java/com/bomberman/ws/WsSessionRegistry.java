package com.bomberman.ws;

import com.bomberman.session.GuestSession;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Maps raw WebSocket transports to their decorated sender, guest session and room.
 * A guest session may be bound to at most one socket for its lifetime.
 */
@Component
public class WsSessionRegistry {

	private static final long MESSAGE_WINDOW_MS = 1_000;
	private static final int MAX_MESSAGES_PER_WINDOW = 60;

	private final ConcurrentMap<String, ClientConnection> connections = new ConcurrentHashMap<>();
	private final ConcurrentMap<UUID, String> sessionOwners = new ConcurrentHashMap<>();

	public ClientConnection add(WebSocketSession decoratedSession) {
		ClientConnection connection = new ClientConnection(decoratedSession);
		connections.put(decoratedSession.getId(), connection);
		return connection;
	}

	public Optional<ClientConnection> get(String webSocketId) {
		return Optional.ofNullable(connections.get(webSocketId));
	}

	public boolean isBound(String webSocketId) {
		ClientConnection connection = connections.get(webSocketId);
		return connection != null && connection.guest() != null;
	}

	public boolean isSessionOwned(UUID sessionId) {
		return sessionOwners.containsKey(sessionId);
	}

	/**
	 * Binds a socket to its guest session and room exactly once.
	 *
	 * @return {@code false} when the socket is already bound or the session belongs to
	 * another socket
	 */
	public boolean bind(String webSocketId, GuestSession guest, String roomId) {
		ClientConnection connection = connections.get(webSocketId);
		if (connection == null) {
			return false;
		}
		synchronized (connection) {
			if (connection.guest() != null) {
				return false;
			}
			String owner = sessionOwners.putIfAbsent(guest.sessionId(), webSocketId);
			if (owner != null && !owner.equals(webSocketId)) {
				return false;
			}
			connection.bind(guest, roomId);
			connection.cancelJoinTimeout();
			return true;
		}
	}

	/** Removes a socket exactly once; safe to call from every close path. */
	public ClientConnection remove(String webSocketId) {
		ClientConnection connection = connections.remove(webSocketId);
		if (connection != null && connection.guest() != null) {
			sessionOwners.remove(connection.guest().sessionId(), webSocketId);
		}
		return connection;
	}

	public List<ClientConnection> connections() {
		return new ArrayList<>(connections.values());
	}

	public List<ClientConnection> connectionsInRoom(String roomId) {
		return connections.values()
			.stream()
			.filter(connection -> roomId.equals(connection.roomId()))
			.toList();
	}

	public List<WebSocketSession> sessionsInRoom(String roomId) {
		return connectionsInRoom(roomId).stream()
			.map(ClientConnection::session)
			.filter(WebSocketSession::isOpen)
			.toList();
	}

	public static final class ClientConnection {

		private final WebSocketSession session;
		private final Deque<Long> recentMessages = new ArrayDeque<>();
		private volatile GuestSession guest;
		private volatile String roomId;
		private volatile long lastPongAt = System.currentTimeMillis();
		private int badMessages;
		private ScheduledFuture<?> joinTimeout;

		private ClientConnection(WebSocketSession session) {
			this.session = session;
		}

		public WebSocketSession session() {
			return session;
		}

		public GuestSession guest() {
			return guest;
		}

		public String roomId() {
			return roomId;
		}

		private void bind(GuestSession guest, String roomId) {
			this.guest = guest;
			this.roomId = roomId;
		}

		/** Sliding one-second window for the 60 messages/second socket limit. */
		public synchronized boolean allowMessage(long nowMs) {
			while (!recentMessages.isEmpty()
					&& nowMs - recentMessages.peekFirst() >= MESSAGE_WINDOW_MS) {
				recentMessages.pollFirst();
			}
			if (recentMessages.size() >= MAX_MESSAGES_PER_WINDOW) {
				return false;
			}
			recentMessages.addLast(nowMs);
			return true;
		}

		public synchronized int recordBadMessage() {
			return ++badMessages;
		}

		public synchronized void joinTimeout(ScheduledFuture<?> future) {
			if (joinTimeout != null) {
				joinTimeout.cancel(false);
			}
			joinTimeout = future;
		}

		public synchronized void cancelJoinTimeout() {
			if (joinTimeout != null) {
				joinTimeout.cancel(false);
				joinTimeout = null;
			}
		}

		public long lastPongAt() {
			return lastPongAt;
		}

		public void touchPong(long nowMs) {
			lastPongAt = nowMs;
		}

	}

}
