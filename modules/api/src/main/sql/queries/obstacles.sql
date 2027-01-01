-- name: createObstacle :one
insert into obstacles (owner, name, gameplay_tags, blocks, end_x, end_y)
values ($owner, $name, $gameplayTags, $blocks, $endX, $endY)
returning id;

-- name: getObstacle :one
select id, owner, name, blocks, end_x, end_y
from obstacles
where id = $id
  and deleted_at is null;

-- name: getRandomAcceptedObstacles :many
select id, owner, name, end_x, end_y
from obstacles
where accepted_at is not null
  and deleted_at is null
order by random()
limit $count;

-- name: getObstacleBlocks :many
select id, blocks
from obstacles
where id = any($ids::int[]);

-- name: getNextObstacleToReview :one
select id
from obstacles
where accepted_at is null
  and deleted_at is null
  and not exists (select 1
                  from obstacle_reviews
                  where obstacle_reviews.obstacle_id = obstacles.id
                    and obstacle_reviews.player_id = $playerId)
-- order by lowest trusted reviews for now
order by (select count(*)
          from obstacle_reviews
          where obstacle_reviews.obstacle_id = obstacles.id
            and obstacle_reviews.trusted), created_at, id
limit 1;

-- name: createObstacleAttempt :exec
-- nullable: $matchId, $courseIndex
insert into obstacle_attempts (id, obstacle_id, player_id, progress, playtime_ticks, completion_ticks, resets, protocol_version,
                               match_id, course_index)
values ($id, $obstacleId, $playerId, $progress, $playtimeTicks, $completionTicks, $resets, $protocolVersion,
        $matchId, $courseIndex)
on conflict (id) do nothing;

-- name: createRaceMatch :exec
insert into race_matches (id, layout, started_at, ended_at)
values ($id, $layout::jsonb, $startedAt, $endedAt)
on conflict (id) do nothing;

-- name: createRaceMatchPlayer :exec
insert into race_match_players (match_id, player_id, place, round, playtime_ticks, hearts, protocol_version)
values ($matchId, $playerId, $place, $round, $playtimeTicks, $hearts, $protocolVersion)
on conflict (match_id, player_id) do nothing;

-- name: upsertObstacleReview :exec
insert into obstacle_reviews (obstacle_id, player_id, attempt_id, trusted, verdict, quality, difficulty)
values ($obstacleId, $playerId, $attemptId, $trusted, $verdict, $quality, $difficulty)
on conflict (obstacle_id, player_id) do update
    set attempt_id = excluded.attempt_id,
        trusted    = excluded.trusted,
        verdict    = excluded.verdict,
        quality    = excluded.quality,
        difficulty = excluded.difficulty,
        updated_at = now();
