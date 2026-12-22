"""Generate service-specific documents from the canonical OpenAPI contract."""
import argparse
import copy
import json
from pathlib import Path

SERVICES = {
    "auth": ("Auth Service", ("/api/auth", "/api/users")),
    "habit": ("Habit Service", ("/api/habits",)),
    "savings": ("Savings Service", ("/api/savings",)),
    "gamification": ("Gamification Service", ("/api/gamification",)),
}


def schema_refs(node):
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "$ref" and isinstance(value, str) and value.startswith("#/components/schemas/"):
                yield value.removeprefix("#/components/schemas/").replace("~1", "/").replace("~0", "~")
            else:
                yield from schema_refs(value)
    elif isinstance(node, list):
        for value in node:
            yield from schema_refs(value)


def split(spec):
    assigned = {name: {} for name in SERVICES}
    for path, operations in spec["paths"].items():
        matches = [
            name for name, (_, prefixes) in SERVICES.items()
            if any(path == prefix or path.startswith(prefix + "/") for prefix in prefixes)
        ]
        if len(matches) != 1:
            raise ValueError(f"Expected exactly one service for {path}: {matches}")
        assigned[matches[0]][path] = operations

    for name, (title, _) in SERVICES.items():
        paths = assigned[name]
        if not paths:
            raise ValueError(f"No paths for {name}")
        doc = copy.deepcopy(spec)
        doc["info"]["title"] = f"CoinHabit · {title}"
        doc["info"]["description"] = (
            "Для защищённых операций используйте JWT, полученный в Auth Service. "
            "В Authorize вставьте сам token без слова Bearer. "
            "Запросы выполняются на текущем сервере и могут изменять базу данных."
        )
        doc["paths"] = copy.deepcopy(paths)
        schemas = doc["components"]["schemas"]
        # Follow references recursively, including cycles, so every retained DTO is complete.
        needed = set()
        pending = list(schema_refs(paths))
        for category, definitions in doc["components"].items():
            if category != "schemas":
                pending.extend(schema_refs(definitions))
        while pending:
            schema = pending.pop()
            if schema not in needed:
                needed.add(schema)
                pending.extend(schema_refs(schemas[schema]))
        doc["components"]["schemas"] = {
            key: value for key, value in schemas.items() if key in needed
        }
        yield name, doc


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    spec = json.loads(args.source.read_text(encoding="utf-8"))
    # Keep the original file byte-for-byte, including its formatting.
    (args.output / "openapi.json").write_bytes(args.source.read_bytes())
    for name, document in split(spec):
        (args.output / f"{name}.json").write_text(
            json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )


if __name__ == "__main__":
    main()
