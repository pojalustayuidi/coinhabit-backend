CREATE TABLE IF NOT EXISTS savings_transactions (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL UNIQUE,
    habit_id uuid NOT NULL,
    user_id uuid NOT NULL,
    successful_day date NOT NULL,
    monthly_spend numeric(14,2) NOT NULL,
    saved_amount numeric(14,2) NOT NULL,
    created_at timestamptz NOT NULL
);

CREATE TABLE IF NOT EXISTS savings_goals (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    title varchar(120) NOT NULL,
    target_amount numeric(14,2) NOT NULL,
    preset_id varchar(50),
    created_at timestamptz NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_savings_habit_day
    ON savings_transactions (habit_id, successful_day);
CREATE INDEX IF NOT EXISTS idx_savings_transactions_user_day
    ON savings_transactions (user_id, successful_day);
CREATE INDEX IF NOT EXISTS idx_savings_goals_user_id ON savings_goals (user_id);
