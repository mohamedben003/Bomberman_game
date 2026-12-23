-- The solo bot was removed from the game. Delete its reserved row when no old match
-- references it; history rows that mention the bot stay intact.
DELETE FROM players p
WHERE p.id = '00000000-0000-0000-0000-00000000b07b'
  AND NOT EXISTS (SELECT 1 FROM participations WHERE player_id = p.id)
  AND NOT EXISTS (SELECT 1 FROM matches WHERE winner_player_id = p.id);
