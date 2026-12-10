-- name: findHub :one
-- Ready as of the Go tracker's last pod sync, which runs every 5s.
select id, cluster_ip, protocol_version
from server_states
where role = 'hub'
  and status = 1
  and ($exclude::text is null or id != $exclude)
limit 1;

-- name: findServer :one
-- The tracker deletes a row once its pod is gone.
select id, cluster_ip, protocol_version
from server_states
where id = $id
  and cluster_ip != '';

-- name: upsertHeartbeat :exec
insert into servers (id, status, protocol_version, last_tick_age_ms, heartbeat_at)
values ($id, $status::server_status, $protocolVersion, $lastTickAgeMs, now())
on conflict (id) do update
    set status           = excluded.status,
        protocol_version = excluded.protocol_version,
        last_tick_age_ms = excluded.last_tick_age_ms,
        heartbeat_at     = excluded.heartbeat_at;
