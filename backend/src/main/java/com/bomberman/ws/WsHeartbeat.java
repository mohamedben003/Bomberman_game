package com.bomberman.ws;

import com.bomberman.ws.WsSessionRegistry.ClientConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;

import java.nio.ByteBuffer;
import java.time.Clock;

/**
 * Sends a ping every 30 seconds. A socket whose pong is more than 90 seconds old is closed and
 * handled like a normal disconnect, which is what the protocol promises.
 */
@Component
public class WsHeartbeat {

	private static final Logger log = LoggerFactory.getLogger(WsHeartbeat.class);
	private static final long PONG_TIMEOUT_MS = 90_000;

	private final WsSessionRegistry registry;
	private final Clock clock;

	public WsHeartbeat(WsSessionRegistry registry, Clock clock) {
		this.registry = registry;
		this.clock = clock;
	}

	@Scheduled(fixedRate = 30_000)
	public void ping() {
		long now = clock.millis();
		for (ClientConnection connection : registry.connections()) {
			try {
				if (!connection.session().isOpen()) {
					continue;
				}
				if (now - connection.lastPongAt() > PONG_TIMEOUT_MS) {
					connection.session().close(new CloseStatus(1008, "Ping timeout"));
					continue;
				}
				connection.session().sendMessage(new PingMessage(ByteBuffer.wrap(new byte[] { 1 })));
			}
			catch (Exception exception) {
				log.debug("Heartbeat failed for {}: {}", connection.session().getId(),
						exception.getMessage());
			}
		}
	}

}
