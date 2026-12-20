"""Create one guest and one habit, then verify the telemetry via Grafana."""
import base64
import json
import os
import time
import urllib.parse
import urllib.request
import uuid

auth = base64.b64encode(("admin:" + os.environ["GRAFANA_PASSWORD"]).encode()).decode()


def grafana(path):
    req = urllib.request.Request("http://127.0.0.1:3000/api/" + path,
                                 headers={"Authorization": "Basic " + auth, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=10) as response:
        return json.load(response)


def query(uid, path, expr):
    url = f"datasources/proxy/uid/{uid}/{path}?" + urllib.parse.urlencode({"query": expr})
    return grafana(url)["data"]["result"]


def post(path, body, headers):
    req = urllib.request.Request("http://127.0.0.1:8080/api/" + path, json.dumps(body).encode(),
                                 {"Content-Type": "application/json", **headers})
    with urllib.request.urlopen(req, timeout=15) as result:
        return result.read()


token = json.loads(post("auth/guest", {}, {}))["token"]
trace = uuid.uuid4().hex
post("habits", [{"title": "Telemetry demo", "monthlySpend": 300}],
     {"Authorization": "Bearer " + token, "traceparent": f"00-{trace}-0123456789abcdef-01"})
print("Demo trace:", trace, flush=True)
for attempt in range(36):
    try:
        dashboard = grafana("dashboards/uid/coinhabit")["dashboard"]
        assert len(dashboard["panels"]) >= 9, "dashboard"
        servers = query("prom", "api/v1/query", "count by(service_name)(http_server_request_duration_seconds_count)")
        observed = {s["metric"].get("service_name") for s in servers}
        assert {"auth-service","habit-service","savings-service","gamification-service"} <= observed, observed
        assert query("prom", "api/v1/query", "rabbitmq_queue_messages_ready"), "RabbitMQ"
        logs = query("loki", "loki/api/v1/query_range",
                     '{service_name="habit-service"} |= "habit.created" | trace_id="' + trace + '"')
        assert logs, "correlated log"
        spans = json.dumps(grafana("datasources/proxy/uid/tempo/api/traces/" + trace))
        assert "habit-service" in spans and "auth-service" in spans, "cross-service trace"
        print("PASS: dashboard, HTTP metrics, RabbitMQ, correlated Loki log, Habit -> Auth trace")
        break
    except (AssertionError, OSError, ValueError, KeyError) as exc:
        print("Waiting for telemetry:", exc, flush=True)
        if attempt == 35:
            raise
        time.sleep(5)
