from __future__ import annotations

import os
import shutil
import subprocess
import sys
from pathlib import Path
from glorouter.config import config_home

SERVICE_NAME = "glorouter-web"
DESCRIPTION = "glorouter dashboard (local web UI)"
DEFAULT_BIND = "0.0.0.0"
DEFAULT_PORT = 8464

class ServiceError(Exception):
    """Autostart setup failed."""

def resolve_glorouter_binary() -> Path:
    name = "glorouter.exe" if sys.platform == "win32" else "glorouter"
    sibling = Path(sys.executable).parent / name
    if sibling.exists():
        return sibling
    found = shutil.which("glorouter")
    if found:
        return Path(found)
    return Path(sys.executable).parent / "glorouter"

def _run(cmd: list[str], *, check: bool = True, capture: bool = False):
    try:
        return subprocess.run(
            cmd,
            check=check,
            capture_output=capture,
            text=True if capture else None,
        )
    except FileNotFoundError as exc:
        raise ServiceError(f"required command not found: {cmd[0]}") from exc
    except subprocess.CalledProcessError as exc:
        out = (exc.stderr or exc.stdout or "").strip()
        msg = f"{cmd[0]} exited with status {exc.returncode}"
        if out:
            msg = f"{msg}: {out}"
        raise ServiceError(msg) from exc

def render_systemd_service(bind_host: str = DEFAULT_BIND, port: int = DEFAULT_PORT) -> str:
    bin_path = resolve_glorouter_binary()
    return f"""[Unit]
Description={DESCRIPTION}
After=network.target

[Service]
Type=simple
ExecStart={bin_path} serve --host {bind_host} --port {port}
Restart=always
RestartSec=5

[Install]
WantedBy=default.target
"""

def systemd_unit_path() -> Path:
    return config_home() / "systemd" / "user" / f"{SERVICE_NAME}.service"

def install(bind_host: str = DEFAULT_BIND, port: int = DEFAULT_PORT) -> Path:
    unit_file = systemd_unit_path()
    unit_file.parent.mkdir(parents=True, exist_ok=True)
    content = render_systemd_service(bind_host, port)
    unit_file.write_text(content)

    _run(["systemctl", "--user", "daemon-reload"])
    _run(["systemctl", "--user", "enable", "--now", f"{SERVICE_NAME}.service"])
    return unit_file

def uninstall() -> None:
    _run(["systemctl", "--user", "disable", "--now", f"{SERVICE_NAME}.service"], check=False)
    unit_file = systemd_unit_path()
    if unit_file.exists():
        unit_file.unlink()
    _run(["systemctl", "--user", "daemon-reload"])

def status() -> str:
    res = _run(["systemctl", "--user", "status", f"{SERVICE_NAME}.service"], check=False, capture=True)
    return res.stdout or res.stderr or ""

def restart() -> None:
    _run(["systemctl", "--user", "restart", f"{SERVICE_NAME}.service"])

def logs(lines: int = 50) -> str:
    res = _run(["journalctl", "--user", "-u", f"{SERVICE_NAME}.service", "-n", str(lines), "--no-pager"], check=False, capture=True)
    return res.stdout or res.stderr or ""
