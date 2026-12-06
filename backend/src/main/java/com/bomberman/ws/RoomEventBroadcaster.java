package com.bomberman.ws;

import com.bomberman.room.RoomService;
import com.bomberman.room.dto.TilesPayload;
import com.bomberman.room.event.MatchEndEvent;
import com.bomberman.room.event.MatchStartEvent;
import com.bomberman.room.event.RoomStateEvent;
import com.bomberman.room.event.SnapshotEvent;
import com.bomberman.room.event.SystemChatEvent;
import com.bomberman.room.event.TilesEvent;
import com.bomberman.session.GuestSession;
import com.bomberman.ws.WsSessionRegistry.ClientConnection;
import com.bomberman.ws.dto.ChatPayload;
import com.bomberman.ws.dto.RoomStatePayload;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Listens to room events and sends the matching frames. Room code never touches sockets; this
 * adapter keeps the transport out of the game and lobby services. Events are published in order,
 * so TILES always precedes the SNAPSHOT of the same tick and MATCH_END is last.
 */
@Component
public class RoomEventBroadcaster {

	private final WsSessionRegistry registry;
	private final WsSender sender;
	private final RoomService rooms;
	private final Clock clock;

	public RoomEventBroadcaster(WsSessionRegistry registry, WsSender sender, RoomService rooms, Clock clock) {
		this.registry = registry;
		this.sender = sender;
		this.rooms = rooms;
		this.clock = clock;
	}

	@EventListener
	public void onRoomState(RoomStateEvent event) {
		Instant now = clock.instant();
		rooms.snapshot(event.roomId()).ifPresent(snapshot -> {
			for (ClientConnection connection : registry.connectionsInRoom(event.roomId())) {
				GuestSession guest = connection.guest();
				if (guest != null) {
					sender.send(connection.session(), WsMessage.of("ROOM_STATE",
							RoomStatePayload.forPlayer(snapshot, guest.playerId(), now)));
				}
			}
		});
	}

	@EventListener
	public void onSystemChat(SystemChatEvent event) {
		ChatPayload payload = new ChatPayload(UUID.randomUUID(), null, event.text(),
				clock.instant().toString(), true);
		sender.broadcast(event.roomId(), WsMessage.of("CHAT", payload));
	}

	@EventListener
	public void onMatchStart(MatchStartEvent event) {
		for (ClientConnection connection : registry.connectionsInRoom(event.roomId())) {
			GuestSession guest = connection.guest();
			if (guest != null) {
				rooms.matchStart(event.roomId(), guest.playerId())
					.ifPresent(payload -> sender.send(connection.session(),
							WsMessage.of("MATCH_START", payload)));
			}
		}
	}

	@EventListener
	public void onTiles(TilesEvent event) {
		sender.broadcast(event.roomId(), WsMessage.of("TILES", new TilesPayload(event.tiles())));
	}

	@EventListener
	public void onSnapshot(SnapshotEvent event) {
		sender.broadcast(event.roomId(), WsMessage.of("SNAPSHOT", event.snapshot()));
	}

	@EventListener
	public void onMatchEnd(MatchEndEvent event) {
		sender.broadcast(event.roomId(), WsMessage.of("MATCH_END", event.payload()));
	}

}
