"""Verify the served API contract and authenticated requests in Chrome."""
import json
import re
import sys
from pathlib import Path
from openapi_spec_validator import validate
from playwright.sync_api import sync_playwright

sys.path.insert(0, str(Path("nginx").resolve()))
from split_openapi import SERVICES, split

spec = json.loads(Path("nginx/openapi.json").read_text())
validate(spec)
expected = {(method, path) for path, methods in spec["paths"].items() for method in methods}
actual = set()
for file in Path(".").glob("*-service/src/main/kotlin/**/*.kt"):
    prefix = None
    for line in file.read_text(encoding="utf-8").splitlines():
        root = re.search(r'@RequestMapping\("([^"]+)"', line)
        if root:
            prefix = root[1]
        match = re.search(r'@(Post|Get|Put|Patch|Delete)Mapping(?:\(([^)]*)\))?', line)
        if match and prefix:
            for tail in re.findall(r'"([^"]*)"', match[2] or "") or [""]:
                actual.add((match[1].lower(), prefix + tail))
assert actual == expected, (actual - expected, expected - actual)

grouped = dict(split(spec))
assigned = {}
for name, document in grouped.items():
    validate(document)
    assert document["security"] == spec["security"]
    assert document["servers"] == spec["servers"]
    assert document["components"]["securitySchemes"] == spec["components"]["securitySchemes"]
    assert not (assigned.keys() & document["paths"].keys()), name
    assigned.update(document["paths"])
assert assigned == spec["paths"]

base = "http://127.0.0.1:8080"
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel="chrome", headless=True)
    page = browser.new_page()
    page.goto(base + "/swagger/")
    assert page.request.get(base + "/swagger/openapi.json").json() == spec
    for name, document in grouped.items():
        response = page.request.get(base + "/swagger/" + name + ".json")
        assert response.ok and response.json() == document, name
    page.wait_for_function("n => document.querySelectorAll('.opblock').length === n", arg=len(expected))
    selector = page.locator("#service")
    assert selector.locator("option").all_text_contents() == [
        "Все сервисы", *(title for title, _ in SERVICES.values())
    ]
    guest = page.request.post(base + "/api/auth/guest", data={})
    assert guest.status == 201
    page.evaluate("token => { ui.preauthorizeApiKey('BearerJWT', token) }", guest.json()["token"])
    for name, tag, path in [
        ("auth", "Auth", "auth/me"),
        ("habit", "Habit", "habits"),
        ("savings", "Savings", "savings/summary"),
        ("gamification", "Gamification", "gamification/progress"),
    ]:
        selector.select_option(label=SERVICES[name][0])
        count = sum(len(methods) for methods in grouped[name]["paths"].values())
        page.wait_for_function(
            """([title, count]) => document.querySelector('.info .title')?.textContent.includes(title)
                && document.querySelectorAll('.opblock').length === count""",
            arg=[grouped[name]["info"]["title"], count],
        )
        block = page.locator("#operations-" + tag + "-get_" + path.replace("/", "_"))
        block.locator(".opblock-summary-control").click()
        block.locator(".try-out__btn").click()
        with page.expect_response(base + "/api/" + path) as result:
            block.locator("button.execute").click()
        if result.value.request.headers.get("authorization") != "Bearer " + guest.json()["token"]:
            raise AssertionError(f"{tag}: missing or changed Bearer token after switch")
        assert result.value.status == 200, (tag, result.value.status)
    selector.select_option(label="Все сервисы")
    page.wait_for_function("n => document.querySelectorAll('.opblock').length === n", arg=len(expected))
    page.evaluate("() => { ui.authActions.logout(['BearerJWT']) }")
    selector.select_option(label="Auth Service")
    page.locator("#operations-Auth-get_auth_me").wait_for()
    page.wait_for_function("n => document.querySelectorAll('.opblock').length === n",
                           arg=sum(map(len, grouped["auth"]["paths"].values())))
    assert not page.evaluate("() => ui.authSelectors.authorized().has('BearerJWT')")
    browser.close()
print("PASS: OpenAPI, controller coverage and Swagger UI switching and authenticated requests for all four services")
