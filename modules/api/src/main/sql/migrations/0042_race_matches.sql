create table race_matches
(
    id         uuid        not null primary key,
    layout     jsonb       not null, -- RaceResult.Layout, the obstacles and timers which were used
    started_at timestamptz not null,
    ended_at   timestamptz not null
);

--> statement-breakpoint
create index idx_race_matches_started_at on race_matches (started_at);

--> statement-breakpoint
create table race_match_players
(
    match_id         uuid     not null references race_matches (id),
    player_id        uuid     not null references player_data (id),
    place            smallint not null,
    round            smallint not null, -- from 1, the one being played when they were done
    playtime_ticks   integer  not null,
    hearts           smallint not null,
    protocol_version integer  not null,

    primary key (match_id, player_id)
);

--> statement-breakpoint
create index idx_race_match_players_player_id on race_match_players (player_id);

--> statement-breakpoint
alter table obstacle_attempts
    add column match_id     uuid references race_matches (id),
    -- index into the entire course generation. see match layout
    add column course_index smallint,
    add constraint obstacle_attempts_match_check check ((match_id is null) = (course_index is null));

--> statement-breakpoint
create index idx_obstacle_attempts_match_id on obstacle_attempts (match_id) where match_id is not null;
