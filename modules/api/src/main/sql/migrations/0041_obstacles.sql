create type map_difficulty as enum ('unrated', 'easy', 'medium', 'hard', 'expert', 'nightmare');

--> statement-breakpoint
create table obstacles
(
    id             integer     not null generated always as identity primary key,
    owner          uuid        not null references player_data (id),
    name           text        not null,
    gameplay_tags  text[]      not null default '{}',
    blocks         bytea       not null,              -- compressed terraform EditBuffer
    end_x          smallint    not null,
    end_y          smallint    not null,
    created_at     timestamptz not null default now(),
    accepted_at    timestamptz,
    deleted_at     timestamptz,
    deleted_by     uuid references player_data (id),
    deleted_reason text
);

--> statement-breakpoint
alter table obstacles alter column blocks set storage external;

--> statement-breakpoint
create index idx_obstacles_owner on obstacles (owner);

--> statement-breakpoint
create table obstacle_attempts
(
    id               uuid        not null primary key,
    obstacle_id      integer     not null references obstacles (id),
    player_id        uuid        not null references player_data (id),
    progress         real        not null check (progress between 0 and 1),
    playtime_ticks   integer     not null,
    completion_ticks integer     not null,  -- the successful run alone, -1 if there was none
    resets           integer     not null,
    protocol_version integer     not null,
    created_at       timestamptz not null default now()
);

--> statement-breakpoint
create index idx_obstacle_attempts_obstacle_id on obstacle_attempts (obstacle_id, created_at);

--> statement-breakpoint
create index idx_obstacle_attempts_player_id on obstacle_attempts (player_id, created_at);

--> statement-breakpoint
create type obstacle_verdict as enum ('accept', 'deny', 'skip');

--> statement-breakpoint
create table obstacle_reviews
(
    obstacle_id integer          not null references obstacles (id),
    player_id   uuid             not null references player_data (id),
    attempt_id  uuid references obstacle_attempts (id),
    trusted     boolean          not null,
    verdict     obstacle_verdict not null,
    quality     map_quality      not null default 'unrated',
    difficulty  map_difficulty   not null default 'unrated',
    created_at  timestamptz      not null default now(),
    updated_at  timestamptz      not null default now(),

    primary key (obstacle_id, player_id)
);
