"""Verify the served API contract and authenticated requests in Chrome."""
import json
import re
from pathlib import Path
from openapi_spec_validator import validate
from playwright.sync_api import sync_playwright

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

base = "http://127.0.0.1:8080"
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel="chrome", headless=True)
    page = browser.new_page()
    page.goto(base + "/swagger/")
    assert page.request.get(base + "/swagger/openapi.json").json() == spec
    page.wait_for_function("n => document.querySelectorAll('.opblock').length === n", arg=len(expected))
    guest = page.request.post(base + "/api/auth/guest", data={})
    assert guest.status == 201
    page.evaluate("token => { ui.preauthorizeApiKey('BearerJWT', token) }", guest.json()["token"])
    for tag, path in [("Auth","auth/me"), ("Habit","habits"), ("Savings","savings/summary"),
                      ("Gamification","gamification/progress")]:
        block = page.locator("#operations-" + tag + "-get_" + path.replace("/", "_"))
        block.locator(".opblock-summary-control").click()
        block.locator(".try-out__btn").click()
        with page.expect_response(base + "/api/" + path) as result:
            block.locator("button.execute").click()
        assert result.value.status == 200, (tag, result.value.status)
    browser.close()
print("PASS: OpenAPI, controller coverage and Swagger UI for all four services")
