#!/usr/bin/env python3
"""Merge sanitized Cloudflare reports into rules/blocklist.txt."""

import json
import os
import re
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WHITELIST = os.path.join(ROOT, "rules", "whitelist.txt")
BLOCKLIST = os.path.join(ROOT, "rules", "blocklist.txt")
REASONS = ("scam", "telemarketer", "spam", "other")


def load_whitelist(path):
    codes = set()
    with open(path, encoding="utf-8") as handle:
        for raw in handle:
            line = raw.split("#", 1)[0].strip()
            if not line or line.startswith("!"):
                continue
            digits = re.sub(r"\D", "", line)
            if not digits:
                continue
            codes.add(digits)
            codes.add(digits.lstrip("0"))
    return codes


def protected(number, codes):
    digits = re.sub(r"\D", "", number)
    if digits in codes or digits.lstrip("0") in codes:
        return True
    if digits.startswith("60"):
        national = digits[2:].lstrip("0")
        if national in codes:
            return True
    return False


def render(chosen):
    lines = [
        "# CallGuard blocklist",
        "# Aggregated from sanitized community reports.",
        "# Numbers are E.164. Lines starting with # or ! are comments.",
    ]
    current = None
    for number, reason in chosen:
        if reason != current:
            lines.append(f"# [{reason}]")
            current = reason
        lines.append(f"{number} # {reason}")
    lines.append("")
    return "\n".join(lines)


def main():
    url = os.environ.get("CF_WORKER_URL", "").strip().rstrip("/")
    token = os.environ.get("CF_EXPORT_TOKEN", "").strip()
    if not url or not token:
        print("CF_WORKER_URL or CF_EXPORT_TOKEN is unset; leaving rules/blocklist.txt unchanged.")
        return 0
    threshold = int(os.environ.get("MIN_REPORTS", "1") or "1")
    request = urllib.request.Request(
        url + "/export",
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/json",
            "User-Agent": "CallGuard-aggregator",
        },
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        payload = json.load(response)
    if isinstance(payload, dict):
        reports = payload.get("reports", [])
    elif isinstance(payload, list):
        reports = payload
    else:
        reports = []
    whitelist = load_whitelist(WHITELIST)
    grouped = {}
    for item in reports:
        if not isinstance(item, dict):
            continue
        number = str(item.get("number", "")).strip()
        reason = str(item.get("reason", "other")).strip().lower()
        client = str(item.get("client_hash", "")).strip().lower()
        if not re.fullmatch(r"\+[1-9]\d{7,14}", number):
            continue
        if reason not in REASONS:
            reason = "other"
        if not re.fullmatch(r"[0-9a-f]{64}", client):
            continue
        if protected(number, whitelist):
            continue
        slot = grouped.setdefault(number, {"clients": set(), "reasons": {}})
        slot["clients"].add(client)
        slot["reasons"][reason] = slot["reasons"].get(reason, 0) + 1
    chosen = []
    for number, info in grouped.items():
        if len(info["clients"]) < threshold:
            continue
        reason = max(info["reasons"].items(), key=lambda pair: (pair[1], pair[0]))[0]
        chosen.append((number, reason))
    chosen.sort()
    os.makedirs(os.path.dirname(BLOCKLIST), exist_ok=True)
    with open(BLOCKLIST, "w", encoding="utf-8") as handle:
        handle.write(render(chosen))
    print(f"wrote {len(chosen)} numbers (threshold {threshold})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
