import copy
import datetime
import hashlib
import json
import pathlib
import re
import sys
import time

IOS = pathlib.Path(__file__).resolve().parent.parent
ADDRESS = "http://127.0.0.1:8765/mcp"
OWNER_VERSION = 5
DAY_MS = 86_400_000
MINUTE_MS = 60_000
DAY_MINUTES = 24 * 60
NAME = "Assistant"
SHARED = ["calendar", "health", "reminders"]
OWNER = "owner"
CONSENT_SOURCE = IOS / "Sources/ReceptorCore/Health/HealthConsent.swift"


def hash_token(token):
    return hashlib.sha256(token.encode()).hexdigest()


def build_client(agent, now_ms):
    return {
        "clientId": f"client-{agent['id']}",
        "clientName": agent["name"],
        "redirectUris": [agent["redirect"]],
        "createdAt": now_ms,
        "metadataDocument": False,
        "registration": "FINISHED",
    }


def build_connection(agent, now_ms):
    return {
        "id": agent["id"],
        "clientId": f"client-{agent['id']}",
        "clientName": agent["name"],
        "redirectUri": agent["redirect"],
        "grant": f"grant-{agent['id']}",
        "createdAt": now_ms,
        "lastUsedAt": now_ms,
        "signedInAt": now_ms,
        "name": agent["name"],
        "via": "",
        "path": {"type": "receptor.core.auth.SignInPath.Unknown"},
    }


def build_token(token, kind, agent, now_ms):
    return {
        "tokenHash": hash_token(token),
        "kind": kind,
        "connectionId": agent["id"],
        "resource": ADDRESS,
        "expiresAt": now_ms + DAY_MS,
    }


def build_oauth(agents, now_ms):
    tokens = {}
    for agent in agents:
        for token, kind in [(agent["token"], "ACCESS"), (agent["token"] + "-refresh", "REFRESH")]:
            tokens[hash_token(token)] = build_token(token, kind, agent, now_ms)
    return {
        "clients": [build_client(agent, now_ms) for agent in agents],
        "connections": [build_connection(agent, now_ms) for agent in agents],
        "codesByHash": {},
        "tokensByHash": tokens,
    }


def build_owner(agents):
    settings = {
        "asking": ["webhooks", "answers", "texts", "shares", "calls"],
        "asksAfterReading": True,
        "asksEveryStep": False,
        "canAct": True,
        "canUseAnyApp": False,
        "code": "none",
        "internet": "off",
        "messagingApps": "always",
        "usesRiskyAbilities": False,
    }
    return {
        "version": OWNER_VERSION,
        "state": {
            "hasFinishedWelcome": True,
            "pause": {"on": {}},
            "deviceAbilities": list(SHARED),
            "agents": {
                agent["id"]: {
                    "abilities": list(agent["abilities"]),
                    "canAskToChange": agent["canAskToChange"],
                    "pause": {"on": {}},
                    "record": {"choice": "careful", "settings": settings},
                }
                for agent in agents
            },
        },
    }


def get_consent_version():
    return int(re.search(r"currentVersion = (\d+)", CONSENT_SOURCE.read_text()).group(1))


def build_picnic():
    today = datetime.date.today()
    sunday = today + datetime.timedelta(days=(6 - today.weekday()) % 7 or 7)
    return f"Picnic in the park, {sunday:%a}, {sunday.day} {sunday:%b %Y}"


def list_moments(agent_id):
    def setup(minutes, value):
        return [(minutes, OWNER, "ability.on", f"This phone: {value}"), (minutes, OWNER, "ability.on", f"{NAME}: {value}")]

    def change(minutes, action, command, item):
        return [(minutes, OWNER, "confirm", f"{NAME}: receptor {command}"), (minutes, agent_id, action, item)]

    def read(minutes, command):
        return [(minutes, agent_id, "cmd", f"receptor {command}")]

    return [
        *setup(DAY_MINUTES + 35, "Apple Health"),
        (DAY_MINUTES + 33, OWNER, "mode.set", f"{NAME}: Careful"),
        *read(DAY_MINUTES - 60, "health daily --type steps"),
        *read(118, "calendar events"),
        *change(96, "reminders.add", "reminders add", "Water the plants"),
        *change(62, "reminders.complete", "reminders complete", "Book the dentist"),
        *change(41, "calendar.add", "calendar add", build_picnic()),
        *read(26, "reminders list"),
        *read(12, "health read --type sleep"),
        *read(3, "calendar events"),
    ]


def build_audit(agent_id, now_ms, entry_count):
    prev = "0" * 64
    lines = []
    for seq, (minutes, actor, action, detail) in enumerate(list_moments(agent_id)[-entry_count:], start=1):
        ts = now_ms - minutes * MINUTE_MS
        fields = [str(seq), str(ts), actor, action, detail, "ok", prev]
        payload = json.dumps(fields, ensure_ascii=False, separators=(",", ":"))
        digest = hashlib.sha256(payload.encode()).hexdigest()
        entry = {"seq": seq, "ts": ts, "actor": actor, "action": action, "detail": detail, "outcome": "ok"}
        lines.append(json.dumps(entry | {"prev": prev, "hash": digest}, ensure_ascii=False))
        prev = digest
    return "\n".join(lines) + "\n"


def write_state(folder, oauth, owner, audit):
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "oauth.json").write_text(json.dumps(oauth))
    (folder / "owner.json").write_text(json.dumps(owner))
    (folder / "audit.jsonl").write_text(audit)
    (folder / "ai-sharing.txt").write_text("allow")


def main():
    states = pathlib.Path(sys.argv[1])
    settings = json.loads(pathlib.Path(sys.argv[2]).read_text())
    home_entries, activity_entries = int(sys.argv[3]), int(sys.argv[4])
    now_ms = int(time.time() * 1000)
    agent = {
        "id": settings["agent"],
        "token": settings["token"],
        "name": NAME,
        "redirect": "https://assistant.example/callback",
        "abilities": SHARED,
        "canAskToChange": True,
    }
    connected_ms = now_ms - (DAY_MINUTES + 42) * MINUTE_MS
    oauth = build_oauth([agent], now_ms)
    for connection in oauth["connections"]:
        connection.update(createdAt=connected_ms, signedInAt=connected_ms, lastUsedAt=now_ms - 3 * MINUTE_MS)
    owner = build_owner([agent])
    owner["state"]["deviceAbilities"] = list(SHARED)
    owner["state"]["healthConsent"] = {"version": get_consent_version(), "atMs": connected_ms}
    sharing = copy.deepcopy(owner)
    for shared in (sharing["state"]["deviceAbilities"], sharing["state"]["agents"][agent["id"]]["abilities"]):
        shared.remove("calendar")
    starting = build_owner([])
    starting["state"]["deviceAbilities"] = []
    write_state(states / "home", oauth, owner, build_audit(agent["id"], now_ms, home_entries))
    write_state(states / "activity", oauth, owner, build_audit(agent["id"], now_ms, activity_entries))
    write_state(states / "share", oauth, sharing, "")
    write_state(states / "start", build_oauth([], now_ms), starting, "")


main()
