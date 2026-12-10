create type server_status as enum ('starting', 'ready', 'draining');

--> statement-breakpoint
create table servers
(
    id               text          not null primary key,
    status           server_status not null,
    protocol_version integer       not null,
    last_tick_age_ms bigint        not null,
    heartbeat_at     timestamptz   not null,
    created_at       timestamptz   not null default now()
);
