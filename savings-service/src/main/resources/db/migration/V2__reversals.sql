-- A reversal can arrive before its accrual. Do not require a parent row.
CREATE TABLE IF NOT EXISTS savings_reversals (
    id uuid PRIMARY KEY,
    original_event_id uuid NOT NULL UNIQUE,
    user_id uuid NOT NULL,
    habit_id uuid NOT NULL,
    successful_day date NOT NULL,
    amount numeric(14,2) NOT NULL CHECK (amount >= 0),
    occurred_at timestamptz NOT NULL
);
