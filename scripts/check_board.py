"""Seed disposable CI data only, then read the public API through NGINX."""
import os
import subprocess
from smoke_auth import call

if os.getenv("GITHUB_ACTIONS") != "true":
    raise SystemExit("CI only")

subprocess.run(["docker", "compose", "exec", "-T", "postgres", "psql", "-U", "postgres",
                "-d", "gamification_db", "-v", "ON_ERROR_STOP=1"], check=True, text=True, input="""
SET TIME ZONE 'UTC';
INSERT INTO competitors(id, alias_name, joined_on)
SELECT gen_random_uuid(), 'fixture' || i, current_date - 6 FROM generate_series(1,3) i;
INSERT INTO game_facts(id,user_id,habit_id,day_date,success,starts_series)
SELECT gen_random_uuid(), c.id, md5(v.h::text)::uuid, current_date - v.d, v.ok, false
FROM competitors c CROSS JOIN (VALUES
 (0,1,true),(6,1,true),(1,1,true),(1,1,true),(1,2,true),(1,2,false),
 (2,1,true),(2,2,true),(3,1,true),(3,2,true),(3,3,true),(3,4,true)
) AS v(d,h,ok) WHERE c.alias_name='fixture1';
""")
guest = call(8080, "POST", "/api/auth/guest", {}, expected=201)
def page(offset):
    return call(8080, "GET", f"/api/gamification/leaderboard?limit=2&offset={offset}", token=guest["token"])

rows = page(0) + page(2)
assert [r["rank"] for r in rows] == [1, 2, 3], rows
assert [r["xp"] for r in rows] == [38, 0, 0], rows
assert len({r["nickname"] for r in rows}) == 3 and not page(3)
