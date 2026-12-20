ALTER TABLE habit_day_records ADD COLUMN IF NOT EXISTS starts_series boolean NOT NULL DEFAULT false;
UPDATE habit_day_records d SET starts_series = true
FROM habit_day_outbox e
WHERE d.original_event_id = e.id AND e.current_streak_days = 1 AND NOT d.starts_series;
