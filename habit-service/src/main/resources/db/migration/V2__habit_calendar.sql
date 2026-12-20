-- Existing accounts used UTC. Rebuild only from actual outbox snapshots.
ALTER TABLE habits
    ADD COLUMN IF NOT EXISTS timezone varchar(255) NOT NULL DEFAULT 'UTC',
    ADD COLUMN IF NOT EXISTS resumed_at timestamptz,
    ADD COLUMN IF NOT EXISTS last_recorded_day date,
    ADD COLUMN IF NOT EXISTS recorded_amount numeric(18,2) NOT NULL DEFAULT 0;

UPDATE habits h
SET last_recorded_day = totals.last_day, recorded_amount = totals.amount
FROM (
    SELECT habit_id, max(successful_day) AS last_day,
           sum(round(monthly_spend / 30, 2)) AS amount
    FROM habit_day_outbox GROUP BY habit_id
) totals
WHERE h.id = totals.habit_id AND h.last_recorded_day IS NULL;
