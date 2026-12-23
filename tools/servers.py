#!/usr/bin/env python3
"""Упаковка серверов Danik VPN в зашифрованный файл.

  python3 tools/servers.py pack            vault/servers.json + vault/conf/*.conf -> app/src/main/assets/servers.bin
  python3 tools/servers.py unpack <папка>  расшифровать конфиги обратно в <папка>/<id>.conf

Чтобы заменить сервер: unpack vault/conf, поправить vault/conf/<id>.conf, затем pack.

Формат файла: 12 байт nonce, затем AES-256-GCM от JSON. Ключ лежит в vault/key.hex,
его же Gradle вшивает в приложение.  Нужен пакет: pip install cryptography
"""
import json
import os
import sys
from pathlib import Path

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

ROOT = Path(__file__).resolve().parent.parent
KEY = ROOT / "vault" / "key.hex"
SPEC = ROOT / "vault" / "servers.json"
CONF = ROOT / "vault" / "conf"
BUNDLE = ROOT / "app" / "src" / "main" / "assets" / "servers.bin"


def key() -> bytes:
    if not KEY.exists():
        KEY.write_text(os.urandom(32).hex() + "\n")
    return bytes.fromhex(KEY.read_text().strip())


def normalize(text: str) -> str:
    """Убирает комментарии, закрывает утечку IPv6 и добавляет PersistentKeepalive.

    Если у туннеля есть IPv6-адрес, но в AllowedIPs нет ::/0, Android пускает
    весь IPv6-трафик мимо VPN и сайты видят настоящий адрес.

    Без PersistentKeepalive движок здоровается с сервером, только когда есть что
    отправить, и молчащий телефон не отличить от молчащего сервера.
    """
    lines = [l.strip() for l in text.splitlines()]
    lines = [l for l in lines if l and not l.startswith("#")]
    has_v6 = any(l.lower().startswith("address") and ":" in l for l in lines)
    out = []
    for line in lines:
        name, _, value = line.partition("=")
        if name.strip().lower() == "allowedips" and has_v6:
            nets = [n.strip() for n in value.split(",") if n.strip()]
            if "0.0.0.0/0" in nets and "::/0" not in nets:
                line = "AllowedIPs = " + ", ".join(nets + ["::/0"])
        out.append(line)
    if not any(l.lower().startswith("persistentkeepalive") for l in out):
        out.append("PersistentKeepalive = 25")  # [Peer] в файле последний
    return "\n".join(out) + "\n"


def pack() -> None:
    servers = []
    for s in json.loads(SPEC.read_text()):
        servers.append({**s, "conf": normalize((CONF / f"{s['id']}.conf").read_text())})
    raw = json.dumps(servers, ensure_ascii=False, separators=(",", ":")).encode()
    nonce = os.urandom(12)
    BUNDLE.parent.mkdir(parents=True, exist_ok=True)
    BUNDLE.write_bytes(nonce + AESGCM(key()).encrypt(nonce, raw, None))
    print(f"{BUNDLE.relative_to(ROOT)}: серверов {len(servers)}, {BUNDLE.stat().st_size} байт")


def unpack(target: str) -> None:
    out = Path(target)
    out.mkdir(parents=True, exist_ok=True)
    data = BUNDLE.read_bytes()
    for s in json.loads(AESGCM(key()).decrypt(data[:12], data[12:], None)):
        (out / f"{s['id']}.conf").write_text(s["conf"])
        print(s["id"])


if __name__ == "__main__":
    if sys.argv[1:] == ["pack"]:
        pack()
    elif len(sys.argv) == 3 and sys.argv[1] == "unpack":
        unpack(sys.argv[2])
    else:
        sys.exit(__doc__)
