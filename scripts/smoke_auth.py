"""Destructive test-data creation: run only against a disposable local/CI Compose stack."""
import base64
import hashlib
import hmac
import json
import os
import subprocess
import time
import urllib.error
import urllib.request
import uuid


def call(port, method, path, body=None, token=None, expected=200):
    data = None if body is None else json.dumps(body).encode()
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    request = urllib.request.Request(f"http://localhost:{port}{path}", data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            code, raw = response.status, response.read()
    except urllib.error.HTTPError as error:
        code, raw = error.code, error.read()
    assert code == expected, f"{method} {path}: expected {expected}, got {code}"
    result = json.loads(raw) if raw else None
    if code in (401, 403, 404):
        assert result["status"] == code and result["code"] and result["message"]
        assert len(result["requestId"]) == 32
    return result


def sql(database, statement):
    subprocess.run(["docker", "compose", "exec", "-T", "postgres", "psql", "-U", "postgres", "-d", database,
                    "-v", "ON_ERROR_STOP=1"], input=statement, text=True, check=True, capture_output=True)


def wait_ready():
    for port, path in [(8080, "/api/auth/me"), (8080, "/api/habits"), (8080, "/api/savings/me"), (8080, "/api/gamification/progress")]:
        deadline = time.monotonic() + 180
        while True:
            try:
                call(port, "GET", path, expected=401)
                break
            except (OSError, AssertionError):
                if time.monotonic() > deadline:
                    raise
                time.sleep(2)


def fake_token(identity, expiry, secret):
    enc = lambda obj: base64.urlsafe_b64encode(json.dumps(obj, separators=(",", ":")).encode()).rstrip(b"=")
    payload = {"sub": identity, "userId": identity, "role": "USER"}
    if expiry is not None:
        payload["exp"] = expiry
    unsigned = enc({"alg": "HS256"}) + b"." + enc(payload)
    return (unsigned + b"." + base64.urlsafe_b64encode(hmac.new(secret.encode(), unsigned, hashlib.sha256).digest()).rstrip(b"=")).decode()


def main():
    wait_ready()
    assert call(8080, "GET", "/healthz") == {"gateway": "UP"}
    call(8080, "GET", "/api/habits-extra", expected=404)
    email = f"{uuid.uuid4()}@example.com"
    credentials = {"email": email, "nickname": "Smoke", "password": "password123"}
    regular = call(8080, "POST", "/api/auth/register", credentials, expected=201)
    assert regular["token"] and regular["user"]["emailVerified"] is False
    call(8080, "POST", "/api/auth/login", {"email": email, "password": "password123"})
    call(8080, "POST", "/api/auth/login", {"email": email, "password": "bad"}, expected=401)
    call(8080, "POST", "/api/auth/register", credentials, expected=409)
    call(8080, "POST", "/api/auth/register", {"email": "bad", "nickname": "", "password": "x"}, expected=400)
    # SMTP is deliberately unavailable in this run. Request failure cannot break login.
    call(8080, "POST", "/api/auth/request-verification", {}, regular["token"])
    call(8080, "POST", "/api/auth/login", {"email": email, "password": "password123"})
    call(8080, "GET", "/api/auth/verify-email?token=invalid", expected=400)

    first = call(8080, "POST", "/api/auth/guest", {}, expected=201)
    second = call(8080, "POST", "/api/auth/guest", {}, expected=201)
    owner, other = first["token"], second["token"]
    owner_id = str(uuid.UUID(first["user"]["id"]))
    assert owner_id != second["user"]["id"]
    assert first["user"]["isGuest"] and first["user"]["email"] == ""
    # Keep both fixtures away from local midnight while the broker is offline.
    # Otherwise the scheduler can legitimately add a new day at both daily rates.
    from datetime import datetime, timedelta, timezone
    now = datetime.now(timezone.utc)
    near_midnight = now.hour in (23, 0)
    zone = "Pacific/Honolulu" if near_midnight else "UTC"
    today = now.astimezone(timezone(timedelta(hours=-10)) if near_midnight else timezone.utc).date()
    habits = [{"title": "Smoke habit", "monthlySpend": 3000}]
    if near_midnight:
        habits[0]["timezone"] = zone
    call(8080, "POST", "/api/habits", habits, owner, 201)
    owned_habits = call(8080, "GET", "/api/habits", token=owner)
    habit_id = str(uuid.UUID(owned_habits[0]["id"]))
    assert call(8080, "GET", "/api/habits", token=other) == []
    call(8080, "PUT", f"/api/habits/{habit_id}", {"title": "Smoke habit", "monthlySpend": 3000}, other, 403)
    call(8080, "PATCH", f"/api/habits/{habit_id}/archive", token=other, expected=403)
    call(8080, "POST", f"/api/habits/{habit_id}/relapse", token=other, expected=403)
    goal = call(8080, "POST", "/api/savings/goals", {"title": "Smoke goal", "targetAmount": 1000}, owner, 201)
    goal_id = str(uuid.UUID(goal["id"]))
    assert call(8080, "GET", "/api/savings/goals", token=other) == []
    call(8080, "GET", f"/api/savings/goals/{goal_id}", token=other, expected=404)
    call(8080, "PUT", f"/api/savings/goals/{goal_id}", {"title": "Stolen", "targetAmount": 50}, other, 404)
    call(8080, "DELETE", f"/api/savings/goals/{goal_id}", token=other, expected=404)
    # Seed one already-confirmed transaction; no change to accrual rules or scheduler.
    sql("savings_db", f"""INSERT INTO savings_transactions
        (id, event_id, habit_id, user_id, successful_day, monthly_spend, saved_amount, created_at)
        VALUES ('{uuid.uuid4()}', '{uuid.uuid4()}', '{habit_id}', '{owner_id}', '2020-01-01', 3000, 100, now());""")
    assert call(8080, "GET", "/api/savings/me", token=owner)["totalSaved"] == 100
    assert call(8080, "GET", "/api/savings/me", token=other)["totalSaved"] == 0

    call(8080, "POST", "/api/auth/guest/upgrade", credentials, owner, 409)
    assert call(8080, "GET", "/api/auth/me", token=owner)["isGuest"]
    credentials["email"] = f"{uuid.uuid4()}@example.com"
    upgraded = call(8080, "POST", "/api/auth/guest/upgrade", credentials, owner)
    assert upgraded["user"]["id"] == owner_id and not upgraded["user"]["isGuest"]
    registered_token = upgraded["token"]
    for path in ("/api/auth/me", "/api/habits", "/api/savings/me"):
        call(8080, "GET", path, token=owner, expected=401)
    call(8080, "PATCH", "/api/users/me", {"nickname": "Test"}, expected=401)
    for invalid in ("   ", "a" * 81, "a\nb"):
        call(8080, "PATCH", "/api/users/me", {"nickname": invalid}, registered_token, 400)
    profile = call(8080, "PATCH", "/api/users/me", {"nickname": "  Updated  "}, registered_token)
    assert profile["id"] == owner_id and profile["nickname"] == "Updated"
    assert call(8080, "GET", "/api/auth/me", token=registered_token)["nickname"] == "Updated"
    assert call(8080, "GET", "/api/auth/me", token=other)["nickname"] != "Updated"
    assert call(8080, "GET", "/api/habits", token=registered_token)[0]["id"] == habit_id
    assert call(8080, "GET", f"/api/savings/goals/{goal_id}", token=registered_token)["goalId"] == goal_id
    assert call(8080, "GET", "/api/savings/me", token=registered_token)["totalSaved"] == 100
    assert call(8080, "GET", "/api/auth/me", token=other)["isGuest"]
    call(8080, "POST", "/api/auth/login", {"email": credentials["email"], "password": "password123"})
    secret = os.environ["JWT_SECRET"]
    bad_tokens = ["invalid", fake_token(owner_id, int(time.time()) - 60, secret),
                  fake_token(owner_id, None, secret), fake_token("bad-uuid", int(time.time()) + 60, secret),
                  fake_token(owner_id, int(time.time()) + 60, "another-secret-value-at-least-32-bytes")]
    for invalid in bad_tokens:
        for port, path in [(8080, "/api/auth/me"), (8080, "/api/habits"), (8080, "/api/savings/me"), (8080, "/api/gamification/progress")]:
            call(port, "GET", path, token=invalid, expected=401)
    # Authenticated principal comes exclusively from the token, not request query parameters.
    assert call(8080, "GET", f"/api/savings/me?userId={owner_id}", token=other)["totalSaved"] == 0
    path = "/api/habits/" + habit_id
    call(8080, "GET", path, token=other, expected=403)
    assert call(8080, "GET", path, token=registered_token)["timezone"] == zone
    changed = call(8080, "PATCH", path, {"title": "  Edited  "}, registered_token)
    assert changed["title"] == "Edited" and changed["monthlySpend"] == 3000
    call(8080, "PATCH", path, {}, registered_token, 400)
    assert call(8080, "POST", path + "/archive", token=registered_token)["status"] == "archived"
    assert not call(8080, "GET", "/api/habits?status=active", token=registered_token)
    call(8080, "POST", path + "/restore", token=other, expected=403)
    assert call(8080, "POST", path + "/restore", token=registered_token)["currentStreakDays"] == 0
    for extra in ({"timezone": "Wrong/City"}, {"startDate": "2999-01-01"}):
        call(8080, "POST", "/api/habits", [{**habits[0], **extra}], registered_token, 400)
    def days_ago(n):
        return (today - timedelta(days=n)).isoformat()

    call(8080, "POST", "/api/habits", [{"title": "Calendar", "timezone": zone, "startDate": days_ago(9),
         "monthlySpend": 3000}], registered_token, 201)
    items = call(8080, "GET", "/api/habits", token=registered_token)
    path = "/api/habits/" + next(h["id"] for h in items if h["title"] == "Calendar")
    call(8080, "PATCH", path, {"monthlySpend": 6000}, registered_token)
    url = path + "/relapses"
    call(8080, "POST", url, {"relapseDate": days_ago(2)}, other, 403)
    for n in (8, -1):
        call(8080, "POST", url, {"relapseDate": days_ago(n)}, registered_token, 400)
    def await_balance(expected):
        deadline = time.monotonic() + 180
        while True:
            balance = call(8080, "GET", "/api/savings/me", token=registered_token)["totalSaved"]
            if balance == expected:
                return
            assert time.monotonic() < deadline, (balance, expected)
            time.sleep(2)

    # Includes the original ownership fixture of 100.
    game = "/api/gamification/"
    def await_xp(expected):
        deadline = time.monotonic() + 90
        while True:
            result = call(8080, "GET", game + "progress", token=registered_token)
            if result["xp"] == expected:
                return result
            assert time.monotonic() < deadline, result
            time.sleep(2)

    await_balance(1000)
    assert await_xp(90)["level"] == 2
    call(8080, "GET", game + "progress", token=owner, expected=401)
    assert call(8080, "GET", game + "progress", token=other)["xp"] == 0
    call(8080, "PUT", game + "leaderboard/me", {"nickname":"Guest"}, other, 403)
    call(8080, "PUT", game + "leaderboard/me", {"nickname":"Tester"}, registered_token, 204)
    member = next(p for p in call(8080, "GET", game + "leaderboard", token=registered_token) if p["mine"])
    assert member["xp"] == 0 and set(member) == {"rank","nickname","xp","level","mine"}
    call(8080, "DELETE", game + "leaderboard/me", token=registered_token, expected=204)
    outage = os.getenv("TEST_BROKER_OUTAGE") == "1"
    if outage:
        subprocess.run(["docker", "compose", "stop", "rabbitmq"], check=True)
    try:
        for n in (2, 7):
            body = {"relapseDate": days_ago(n)}
            assert call(8080, "POST", url, body, registered_token, 201)["created"]
            assert not call(8080, "POST", url, body, registered_token)["created"]
        if outage:
            time.sleep(7)
            assert call(8080, "GET", "/api/savings/me", token=registered_token)["totalSaved"] == 1000
    finally:
        if outage:
            subprocess.run(["docker", "compose", "start", "rabbitmq"], check=True)
    await_balance(800)
    if outage:
        # Simulate lost publisher confirmations on the disposable CI database.
        hid = uuid.UUID(path.split("/")[-1])
        sql("habit_db", f"UPDATE habit_change_outbox SET published=false WHERE habit_id='{hid}' AND event_type='HabitDayRevoked'")
        time.sleep(15)
        sql("habit_db", f"""SELECT 1 / (count(*)=2)::int FROM habit_change_outbox
            WHERE habit_id='{hid}' AND published AND event_type='HabitDayRevoked'""")
        sql("savings_db", f"SELECT 1 / (count(*)=2)::int FROM savings_reversals WHERE habit_id='{hid}'")
        assert call(8080, "GET", "/api/savings/me", token=registered_token)["totalSaved"] == 800
    stats = call(8080, "GET", path + "/stats", token=registered_token)
    assert stats["currentStreak"] == 1 and stats["longestStreak"] == 4, stats
    assert stats["totalSuccessfulDays"] == 7 and stats["relapseCount"] == 2, stats
    assert stats["savedAmount"] == 700, stats
    rows = call(8080, "GET", path + "/history?from=" + days_ago(9), token=registered_token)
    assert len(rows) == 10 and rows[-1]["status"] == "PENDING"
    assert rows[-3]["status"] == "RELAPSED" and rows[-3]["amount"] == 0
    assert rows[-2]["amount"] == 100
    def savings(route, token=registered_token, status=200):
        return call(8080, "GET", "/api/savings/" + route, token=token, expected=status)

    hid = path.split("/")[-1]
    assert savings("summary")["totalSaved"] == 800
    totals = {item["habitId"]: item["totalSaved"] for item in savings("by-habit")}
    assert totals[hid] == 700 and sum(totals.values()) == 800
    goal_state = savings("goals/" + str(goal_id))
    assert goal_state["remainingAmount"] == 200 and goal_state["progressPercent"] == 80
    assert not goal_state["achieved"]
    for period in ("day", "week", "month"):
        route = f"analytics?period={period}&from={days_ago(9)}&to={days_ago(0)}&habitId={hid}"
        points = savings(route)
        assert sum(p["amount"] for p in points) == 700
        assert all(p["amount"] == 0 for p in savings(route, other))
        if period == "day":
            assert len(points) == 10 and points[-3]["amount"] == points[-8]["amount"] == 0
    ledger = []
    for page in range(3):
        part = savings(f"transactions?size=4&page={page}&habitId={hid}")
        assert part["hasNext"] == (page < 2)
        ledger.extend(part["items"])
    assert len(ledger) == len({row["eventId"] for row in ledger}) == 11
    assert sum(row["amount"] for row in ledger) == 700
    assert sum(row["type"] == "REVERSAL" for row in ledger) == 2
    assert not savings(f"transactions?habitId={hid}", other)["items"]
    assert not savings("by-habit", other)
    for route in ("transactions?size=101", "transactions?page=-1", "analytics?period=bad",
                  "analytics?from=2025-01-02&to=2025-01-01", "analytics?from=invalid"):
        savings(route, status=400)
    assert await_xp(70)["level"] == 2
    badges = call(8080, "GET", game + "achievements", token=registered_token)
    assert {b["code"] for b in badges if b["earned"]} == {"STREAK_1", "STREAK_3"}
    assert len(call(8080, "GET", game + "transactions", token=registered_token)) == 7
    print("PASS: net reports, pagination, goal progress and isolation")
    print("PASS: calendar, historical rates, duplicate reports and streaks")
    print("PASS: SMTP outage, registration/login, independent guests, all-service JWT rejection, ownership, upgrade with persisted data")


if __name__ == "__main__":
    main()
