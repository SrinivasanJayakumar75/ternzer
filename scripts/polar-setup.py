#!/usr/bin/env python3
"""Create or update Ternzer's Polar products and webhook endpoint.

Usage (on the VPS, from the project root):
    python3 scripts/polar-setup.py

It reads .env, uses DP_POLAR_ACCESS_TOKEN, and writes these keys back:
    DP_POLAR_HOBBY_PRODUCT_ID
    DP_POLAR_PRODUCT_ID
    DP_POLAR_HOBBY_YEARLY_PRODUCT_ID
    DP_POLAR_YEARLY_PRODUCT_ID
    DP_POLAR_WEBHOOK_SECRET
    DP_POLAR_PRICE_MINOR
    DP_POLAR_HOBBY_PRICE_MINOR
    DP_POLAR_YEARLY_PRICE_MINOR
    DP_POLAR_HOBBY_YEARLY_PRICE_MINOR
    DP_POLAR_CURRENCY

The script is idempotent: run it again after changing prices or event settings.
No secret values are printed.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import ssl
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

API_VERSION = "2026-10"
DEFAULT_SERVER = "https://api.polar.sh"
USER_AGENT = "Ternzer-Polar-Setup/1.0"

PLANS = (
    {
        "plan": "hobby",
        "interval": "month",
        "name": "Ternzer Hobby",
        "amount": 38_500,
        "fallback_amount": 399,
        "id_key": "DP_POLAR_HOBBY_PRODUCT_ID",
        "price_key": "DP_POLAR_HOBBY_PRICE_MINOR",
        "fallback_key": "DP_POLAR_HOBBY_USD_PRICE_MINOR",
        "description": "For side projects and small apps that still need real deploys. Billed monthly.",
    },
    {
        "plan": "pro",
        "interval": "month",
        "name": "Ternzer Pro",
        "amount": 179_500,
        "fallback_amount": 1_899,
        "id_key": "DP_POLAR_PRODUCT_ID",
        "price_key": "DP_POLAR_PRICE_MINOR",
        "fallback_key": "DP_POLAR_USD_PRICE_MINOR",
        "description": "For teams shipping production apps, databases, and services every day. Billed monthly.",
    },
    {
        "plan": "hobby",
        "interval": "year",
        "name": "Ternzer Hobby (Yearly)",
        "amount": 462_000,
        "fallback_amount": 4_788,
        "id_key": "DP_POLAR_HOBBY_YEARLY_PRODUCT_ID",
        "price_key": "DP_POLAR_HOBBY_YEARLY_PRICE_MINOR",
        "fallback_key": "DP_POLAR_HOBBY_YEARLY_USD_PRICE_MINOR",
        "description": "For side projects and small apps that still need real deploys. Billed yearly.",
    },
    {
        "plan": "pro",
        "interval": "year",
        "name": "Ternzer Pro (Yearly)",
        "amount": 2_154_000,
        "fallback_amount": 22_788,
        "id_key": "DP_POLAR_YEARLY_PRODUCT_ID",
        "price_key": "DP_POLAR_YEARLY_PRICE_MINOR",
        "fallback_key": "DP_POLAR_YEARLY_USD_PRICE_MINOR",
        "description": "For teams shipping production apps, databases, and services every day. Billed yearly.",
    },
)

WEBHOOK_EVENTS = [
    "subscription.created",
    "subscription.updated",
    "subscription.active",
    "subscription.canceled",
    "subscription.uncanceled",
    "subscription.cycled",
    "subscription.revoked",
    "subscription.past_due",
    "subscription.paused",
    "subscription.resumed",
    "subscription.migrated",
    "customer.state_changed",
]


class PolarError(RuntimeError):
    def __init__(self, status: int, detail: str):
        super().__init__(f"Polar API error {status}: {detail}")
        self.status = status
        self.detail = detail


def parse_env(path: Path) -> tuple[dict[str, str], list[str]]:
    if not path.exists():
        raise SystemExit(f"{path} not found. Copy .env.production.example first.")
    lines = path.read_text(encoding="utf-8-sig").splitlines()
    values: dict[str, str] = {}
    for line in lines:
        match = re.match(r"^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$", line)
        if not match:
            continue
        value = match.group(2).strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        values[match.group(1)] = value
    return values, lines


def write_env(path: Path, updates: dict[str, str]) -> None:
    lines = path.read_text(encoding="utf-8-sig").splitlines()
    seen: set[str] = set()
    result: list[str] = []
    for line in lines:
        match = re.match(r"^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$", line)
        if match and match.group(1) in updates:
            key = match.group(1)
            result.append(f"{key}={updates[key]}")
            seen.add(key)
        else:
            result.append(line)
    for key, value in updates.items():
        if key not in seen:
            result.append(f"{key}={value}")
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text("\n".join(result) + "\n", encoding="utf-8")
    os.chmod(tmp, 0o600)
    os.replace(tmp, path)


def api(
    method: str,
    path: str,
    token: str,
    base: str,
    body: dict[str, Any] | None = None,
    query: dict[str, Any] | None = None,
) -> Any:
    url = base.rstrip("/") + path
    if query:
        url += "?" + urllib.parse.urlencode(query, doseq=True)
    data = json.dumps(body).encode("utf-8") if body is not None else None
    request = urllib.request.Request(
        url,
        data=data,
        method=method,
        headers={
            "Authorization": f"Bearer {token}",
            "Polar-Version": API_VERSION,
            "Content-Type": "application/json",
            "Accept": "application/json",
            "User-Agent": USER_AGENT,
        },
    )
    context = ssl.create_default_context()
    try:
        with urllib.request.urlopen(request, timeout=30, context=context) as response:
            raw = response.read()
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as error:
        raw = error.read().decode("utf-8", errors="replace")
        detail = raw[:500]
        try:
            parsed = json.loads(raw)
            value = parsed.get("detail") or parsed.get("error") or parsed
            detail = json.dumps(value) if not isinstance(value, str) else value
        except Exception:
            pass
        raise PolarError(error.code, detail) from None
    except urllib.error.URLError as error:
        raise SystemExit(f"Could not reach Polar at {base}: {error.reason}") from None


def list_all(
    path: str,
    token: str,
    base: str,
    query: dict[str, Any] | None = None,
) -> list[dict[str, Any]]:
    items: list[dict[str, Any]] = []
    page = 1
    while True:
        params = dict(query or {})
        params.update({"page": page, "limit": 100})
        payload = api("GET", path, token, base, query=params)
        items.extend(payload.get("items") or [])
        pagination = payload.get("pagination") or {}
        if page >= int(pagination.get("max_page") or page):
            break
        page += 1
    return items


def product_payload(plan: dict[str, Any], currency: str, create: bool) -> dict[str, Any]:
    prices = [
        {
            "amount_type": "fixed",
            "price_amount": plan["amount"],
            "price_currency": currency,
        }
    ]
    # Polar requires the organization's default presentment currency to be
    # present on every product. This organization defaults to USD.
    if currency != "usd" and plan.get("fallback_amount"):
        prices.append(
            {
                "amount_type": "fixed",
                "price_amount": plan["fallback_amount"],
                "price_currency": "usd",
            }
        )
    payload: dict[str, Any] = {
        "name": plan["name"],
        "description": plan["description"],
        "visibility": "public",
        "prices": prices,
        "metadata": {
            "ternzer_plan": plan["plan"],
            "ternzer_interval": plan["interval"],
        },
    }
    if create:
        payload["recurring_interval"] = plan["interval"]
        payload["recurring_interval_count"] = 1
    return payload


def find_product(
    products: list[dict[str, Any]], plan: dict[str, Any]
) -> dict[str, Any] | None:
    for product in products:
        metadata = product.get("metadata") or {}
        same_plan = str(metadata.get("ternzer_plan", "")).lower() == plan["plan"]
        # Products created before yearly billing have no interval metadata; they are monthly.
        interval = str(metadata.get("ternzer_interval") or "month").lower()
        if same_plan and interval == plan["interval"]:
            return product
    for product in products:
        if str(product.get("name", "")).strip().lower() == plan["name"].lower():
            return product
    return None


def ensure_product(
    plan: dict[str, Any], values: dict[str, str], token: str, base: str, currency: str
) -> str:
    configured_id = values.get(plan["id_key"], "").strip()
    if configured_id:
        try:
            existing_product = api("GET", f"/v1/products/{configured_id}", token, base)
            existing_interval = str(existing_product.get("recurring_interval") or "month").lower()
            if existing_interval != plan["interval"]:
                print(
                    f"{plan['name']}: configured product {configured_id} is billed "
                    f"{existing_interval}, expected {plan['interval']}; searching for the right product"
                )
                configured_id = ""
            else:
                product = api(
                    "PATCH",
                    f"/v1/products/{configured_id}",
                    token,
                    base,
                    body=product_payload(plan, currency, create=False),
                )
                print(f"{plan['name']}: updated product {product['id']}")
                return product["id"]
        except PolarError as error:
            if error.status != 404:
                raise
            print(f"{plan['name']}: configured product {configured_id} no longer exists; searching")

    products = list_all("/v1/products/", token, base)
    existing = find_product(products, plan)
    if existing:
        product = api(
            "PATCH",
            f"/v1/products/{existing['id']}",
            token,
            base,
            body=product_payload(plan, currency, create=False),
        )
        print(f"{plan['name']}: updated product {product['id']}")
        return product["id"]

    product = api(
        "POST",
        "/v1/products/",
        token,
        base,
        body=product_payload(plan, currency, create=True),
    )
    print(f"{plan['name']}: created product {product['id']}")
    return product["id"]


def ensure_webhook(
    url: str, token: str, base: str, enabled: bool
) -> str:
    endpoints = list_all("/v1/webhooks/endpoints", token, base)
    existing = next((item for item in endpoints if item.get("url") == url), None)
    payload = {
        "url": url,
        "name": "Ternzer billing",
        "api_version": API_VERSION,
        "format": "raw",
        "events": WEBHOOK_EVENTS,
        "enabled": enabled,
    }
    if existing:
        endpoint = api(
            "PATCH",
            f"/v1/webhooks/endpoints/{existing['id']}",
            token,
            base,
            body=payload,
        )
        print(f"Webhook: updated endpoint {endpoint['id']} (enabled={enabled})")
    else:
        endpoint = api("POST", "/v1/webhooks/endpoints", token, base, body=payload)
        print(f"Webhook: created endpoint {endpoint['id']} (enabled={enabled})")

    secret = endpoint.get("secret") or ""
    if not secret:
        raise SystemExit("Polar did not return a webhook secret")
    return secret


def main() -> None:
    parser = argparse.ArgumentParser(description="Configure Ternzer products and webhook in Polar.")
    parser.add_argument(
        "--env-file",
        default=str(Path(__file__).resolve().parent.parent / ".env"),
        help="Path to the .env file (default: project root .env)",
    )
    args = parser.parse_args()

    env_path = Path(args.env_file)
    values, _ = parse_env(env_path)

    token = values.get("DP_POLAR_ACCESS_TOKEN", "").strip()
    if not token:
        raise SystemExit("DP_POLAR_ACCESS_TOKEN is blank in .env")

    base = values.get("DP_POLAR_SERVER", DEFAULT_SERVER).strip() or DEFAULT_SERVER
    currency = (values.get("DP_POLAR_CURRENCY", "inr").strip() or "inr").lower()

    console_host = values.get("DP_CONSOLE_HOST", "").strip()
    webhook_url = values.get("DP_POLAR_WEBHOOK_URL", "").strip()
    if not webhook_url:
        if not console_host:
            raise SystemExit("Set DP_CONSOLE_HOST or DP_POLAR_WEBHOOK_URL in .env")
        webhook_url = f"https://{console_host}/api/v1/hooks/polar"

    enabled_value = values.get("DP_POLAR_WEBHOOK_ENABLED", "true").strip().lower()
    webhook_enabled = enabled_value not in {"false", "0", "no", "off"}

    print(f"Polar server: {base}")
    if "sandbox" in base:
        print("WARNING: using the Polar sandbox; products and webhooks are not live.")
    if not webhook_url.startswith("https://"):
        print("WARNING: webhook URL is not HTTPS; Polar may reject or fail delivery.")

    updates: dict[str, str] = {
        "DP_POLAR_CURRENCY": currency,
    }

    plans = [dict(plan) for plan in PLANS]
    for plan in plans:
        raw = values.get(plan["fallback_key"], "").strip()
        if raw:
            try:
                plan["fallback_amount"] = int(raw)
            except ValueError:
                raise SystemExit(f"{plan['fallback_key']} must be an integer amount in cents")

    for plan in plans:
        product_id = ensure_product(plan, values, token, base, currency)
        updates[plan["id_key"]] = product_id
        updates[plan["price_key"]] = str(plan["amount"])
        updates[plan["fallback_key"]] = str(plan["fallback_amount"])

    secret = ensure_webhook(webhook_url, token, base, webhook_enabled)
    updates["DP_POLAR_WEBHOOK_SECRET"] = secret
    updates["DP_POLAR_WEBHOOK_URL"] = webhook_url
    updates["DP_POLAR_WEBHOOK_ENABLED"] = "true" if webhook_enabled else "false"

    write_env(env_path, updates)

    print()
    print("Polar configuration written to .env:")
    for plan in plans:
        print(f"  {plan['id_key']}={updates[plan['id_key']]}")
        print(f"  {plan['price_key']}={updates[plan['price_key']]}")
        print(f"  {plan['fallback_key']}={updates[plan['fallback_key']]}")
    print(f"  DP_POLAR_WEBHOOK_URL={webhook_url}")
    print(f"  DP_POLAR_WEBHOOK_SECRET=<written, {len(secret)} characters>")
    print()
    print("Restart the API and worker so they pick up the new values.")


if __name__ == "__main__":
    try:
        main()
    except PolarError as error:
        sys.exit(f"ERROR: {error}")
    except KeyboardInterrupt:
        sys.exit(130)
