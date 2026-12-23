-- Stable player row for the solo-mode bot. Every bot match reuses this row, so match history
-- can list the bot like any other participant (participations.player_id references players.id).
INSERT INTO players (id, nickname, created_at)
VALUES ('00000000-0000-0000-0000-00000000b07b', 'Bot', now())
ON CONFLICT (id) DO NOTHING;
