CREATE TABLE game_facts (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    habit_id uuid NOT NULL,
    day_date date NOT NULL,
    success boolean NOT NULL
);
CREATE INDEX game_facts_user_day ON game_facts(user_id, day_date);
CREATE TABLE competitors (
    id uuid PRIMARY KEY,
    alias_name varchar(80) NOT NULL,
    joined_on date NOT NULL
);
