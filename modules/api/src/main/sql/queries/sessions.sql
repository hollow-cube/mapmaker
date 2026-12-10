-- name: countPlayerSessions :one
-- not-null: count
select count(*) as count
from player_sessions;

-- name: touchPlayerSessions :exec
-- The players a server reports as connected; sessions not touched for 30s are expired.
update player_sessions
set last_seen = now()
where server_id = $serverId
  and player_id = any ($players::uuid[]);
