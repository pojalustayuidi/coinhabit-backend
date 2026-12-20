"""Disposable Compose stack only. No direct writes to the databases."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from decimal import Decimal
import json
import os
import subprocess
from threading import Barrier
import time
import urllib.request

from smoke_auth import call

guest = call(8080, "POST", "/api/auth/guest", {}, expected=201)
token = guest["token"]
# Keep the test away from a local date change even when CI starts at UTC midnight.
zone = "Pacific/Honolulu" if datetime.now(timezone.utc).hour in (0, 23) else "UTC"
tz = timezone(timedelta(hours=-10)) if zone != "UTC" else timezone.utc
today = datetime.now(tz).date()


def api(method, path, body=None, status=200):
    return call(8080, method, "/api/" + path, body, token, status)


def eventually(amount, xp):
    deadline = time.monotonic() + 180
    while True:
        actual = (Decimal(str(api("GET", "savings/summary")["totalSaved"])),
                  api("GET", "gamification/progress")["xp"])
        if actual == (Decimal(amount), xp):
            return
        assert time.monotonic() < deadline, actual
        time.sleep(2)


def race(path, body=None, count=8):
    barrier = Barrier(count)

    def send(_):
        req = urllib.request.Request("http://127.0.0.1:8080/api/" + path,
            data=json.dumps(body).encode() if body else None, method="POST",
            headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
        barrier.wait(timeout=15)
        with urllib.request.urlopen(req, timeout=30) as response:
            return response.status, json.load(response)

    with ThreadPoolExecutor(max_workers=count) as pool:
        return list(pool.map(send, range(count)))


start = (today - timedelta(days=3)).isoformat()
batch = [{"title": str(rate), "monthlySpend": rate, "timezone": zone, "startDate": start}
         for rate in (100, 3000, 6000, 9000)]
api("POST", "habits", batch + [dict(batch[0], timezone="Invalid/Zone")], 400)
assert api("GET", "habits") == []
api("POST", "habits", batch, 201)
paths = {h["title"]: "habits/" + h["id"] for h in api("GET", "habits")}
assert len(paths) == 4
for title, path in paths.items():
    api("PATCH", path, {"title": title})
eventually("1809.99", 45)

yesterday = {"relapseDate": (today - timedelta(days=1)).isoformat()}
for title in ("100", "3000"):
    path = paths[title]
    responses = race(path + "/relapses", yesterday)
    assert sorted(code for code, _ in responses) == [200] * 7 + [201]
    assert sum(row["created"] for _, row in responses) == 1
    stats = api("GET", path + "/stats")
    assert stats["totalSuccessfulDays"] == 2 and stats["relapseCount"] == 1
    assert stats["currentStreak"] == 0 and stats["longestStreak"] == 2
eventually("1706.66", 43)
path = paths["6000"]
assert all(h["status"] == "archived" for _, h in race(path + "/archive"))
assert all(h["currentStreakDays"] == 0 for _, h in race(path + "/restore"))
stats = api("GET", path + "/stats")
assert stats["totalSuccessfulDays"] == stats["longestStreak"] == 3
assert stats["savedAmount"] == 600
total = sum(Decimal(str(h["savedAmount"])) for h in api("GET", "habits"))
assert total == Decimal("1706.66")
ledger = api("GET", "savings/transactions?size=100")
assert not ledger["hasNext"] and len(ledger["items"]) == 14
assert sum(Decimal(str(row["amount"])) for row in ledger["items"]) == total
assert sum(row["xp"] for row in api("GET", "gamification/transactions")) == 43
print("PASS: atomic batch, 32 concurrent requests in four groups, 14 ledger entries, 1706.66 and 43 XP")

# Restart applications on the disposable runner only. Keep the same token.
if os.environ.get("GITHUB_ACTIONS") == "true":
    services = ["auth-service", "habit-service", "savings-service", "gamification-service"]
    subprocess.run(["docker", "compose", "restart", *services], check=True, timeout=120)
    deadline = time.monotonic() + 210
    while True:
        ready = subprocess.check_output(
            ["docker", "compose", "ps", "--status", "running", "--format", "{{.Service}} {{.Health}}"],
            text=True).splitlines()
        if all(name + " healthy" in ready for name in services):
            break
        assert time.monotonic() < deadline, ready
        time.sleep(3)
    assert api("GET", "auth/me")["id"] == guest["user"]["id"]
    assert {h["id"] for h in api("GET", "habits")} == {p.split("/")[-1] for p in paths.values()}
    eventually("1706.66", 43)
    assert len(api("GET", "savings/transactions?size=100")["items"]) == 14
    print("PASS: same session, habits, ledger, balance and XP after restarting four applications")
