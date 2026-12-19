-- Existing Hibernate tables are retained. Hibernate validates mappings after migration.
CREATE TABLE IF NOT EXISTS habits (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    title varchar(255) NOT NULL,
    monthly_spend numeric(10,2) NOT NULL,
    start_date timestamptz NOT NULL,
    current_streak_days integer NOT NULL,
    status varchar(255) NOT NULL,
    last_relapse_at timestamptz,
    completed_days_before_current_streak integer NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS habit_day_outbox (
    id uuid PRIMARY KEY,
    habit_id uuid NOT NULL,
    user_id uuid NOT NULL,
    successful_day date NOT NULL,
    current_streak_days integer NOT NULL,
    monthly_spend numeric(10,2) NOT NULL,
    created_at timestamptz NOT NULL,
    published boolean NOT NULL DEFAULT false
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_habit_successful_day
    ON habit_day_outbox (habit_id, successful_day);
CREATE INDEX IF NOT EXISTS idx_habits_user ON habits (user_id);
CREATE INDEX IF NOT EXISTS idx_outbox_pending
    ON habit_day_outbox (successful_day) WHERE NOT published;
