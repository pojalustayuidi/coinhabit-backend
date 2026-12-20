CREATE TABLE IF NOT EXISTS habit_day_records (
    id uuid PRIMARY KEY,
    habit_id uuid NOT NULL REFERENCES habits(id),
    day_date date NOT NULL,
    status varchar(255) NOT NULL,
    amount numeric(14,2) NOT NULL,
    original_event_id uuid,
    reported_at timestamptz,
    CONSTRAINT uk_calendar_day UNIQUE (habit_id, day_date)
);

CREATE TABLE IF NOT EXISTS habit_change_outbox (
    id uuid PRIMARY KEY,
    habit_id uuid NOT NULL REFERENCES habits(id),
    user_id uuid NOT NULL,
    day_date date NOT NULL,
    event_type varchar(255) NOT NULL,
    created_at timestamptz NOT NULL,
    original_event_id uuid,
    amount numeric(14,2) NOT NULL,
    published boolean NOT NULL DEFAULT false
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_habit_change
    ON habit_change_outbox(habit_id, day_date, event_type);
CREATE INDEX IF NOT EXISTS idx_pending_changes
    ON habit_change_outbox(created_at) WHERE NOT published;

-- Backfill only known facts. Never replay historical awards.
INSERT INTO habit_day_records(id, habit_id, day_date, status, amount, original_event_id)
SELECT e.id, e.habit_id, e.successful_day, 'SUCCESS', round(e.monthly_spend / 30, 2), e.id
FROM habit_day_outbox e JOIN habits h ON h.id=e.habit_id
ON CONFLICT (habit_id, day_date) DO NOTHING;

INSERT INTO habit_day_records(id, habit_id, day_date, status, amount, reported_at)
SELECT gen_random_uuid(), id, (last_relapse_at AT TIME ZONE timezone)::date, 'RELAPSED', 0, last_relapse_at
FROM habits WHERE last_relapse_at IS NOT NULL
ON CONFLICT (habit_id, day_date) DO NOTHING;
