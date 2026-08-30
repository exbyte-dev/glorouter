from __future__ import annotations

import json
import os
import sys
from pathlib import Path
import click

from glorouter.client import GloClient, GloError, BEARER_MAP, BEARER_REVERSE
from glorouter.config import config_path, load_config, DEFAULT_HOST, DEFAULT_USERNAME
from glorouter import ussd_store
from glorouter import service as service_mod

def format_bytes(bytes_val) -> str:
    try:
        b = float(bytes_val)
    except (ValueError, TypeError):
        return "0 B"
    for unit in ["B", "KB", "MB", "GB", "TB"]:
        if b < 1024.0 or unit == "TB":
            return f"{b:.2f} {unit}"
        b /= 1024.0
    return f"{b:.2f} TB"

def format_rate(rate_val) -> str:
    try:
        r = float(rate_val)
    except (ValueError, TypeError):
        return "0 B/s"
    for unit in ["B/s", "KB/s", "MB/s", "GB/s"]:
        if r < 1024.0 or unit == "GB/s":
            return f"{r:.2f} {unit}"
        r /= 1024.0
    return f"{r:.2f} GB/s"

def format_duration(seconds) -> str:
    try:
        s = int(seconds)
    except (ValueError, TypeError):
        return "0s"
    m, s = divmod(s, 60)
    h, m = divmod(m, 60)
    d, h = divmod(h, 24)
    parts = []
    if d: parts.append(f"{d}d")
    if h: parts.append(f"{h}h")
    if m: parts.append(f"{m}m")
    parts.append(f"{s}s")
    return " ".join(parts)

def parse_net_type(net_type_ex) -> str:
    types = {
        "101": "4G LTE",
        "46": "3G / HSPA+",
        "41": "3G / WCDMA",
        "19": "LTE",
        "0": "No Service",
    }
    return types.get(str(net_type_ex), f"Mode {net_type_ex}")

def render_signal_bars(bars_str) -> str:
    try:
        bars = int(bars_str)
    except (ValueError, TypeError):
        bars = 0
    bars = max(0, min(5, bars))
    filled = "█" * bars
    empty = "░" * (5 - bars)
    return f"[{filled}{empty}] {bars}/5"

@click.group()
@click.pass_context
def main(ctx):
    """Glo Router CLI for Huawei HiLink CPE devices."""
    cfg = load_config()
    ctx.obj = GloClient(host=cfg.host, username=cfg.username, password=cfg.password)

@main.command()
@click.pass_obj
def status(client: GloClient):
    """Show router device and network status."""
    try:
        device = client.get_device_info()
        status_data = client.get_monitoring_status()
        plmn = client.get_net_plmn()
    except GloError as e:
        raise click.ClickException(str(e))

    # Device section
    click.echo(click.style("Device Information", fg="cyan", bold=True))
    click.echo(f"  Device Name:      {device.get('DeviceName', 'N/A')}")
    click.echo(f"  Model:            {device.get('Model', 'N/A')}")
    if device.get('HardwareVersion') and device.get('HardwareVersion') != 'N/A':
        click.echo(f"  Hardware Version: {device.get('HardwareVersion')}")
    if device.get('SoftwareVersion') and device.get('SoftwareVersion') != '-':
        click.echo(f"  Software Version: {device.get('SoftwareVersion')}")
    if device.get('SerialNumber') and device.get('SerialNumber') != 'N/A':
        click.echo(f"  Serial Number:    {device.get('SerialNumber')}")
    if device.get('UpTime'):
        click.echo(f"  Device Uptime:    {format_duration(device.get('UpTime'))}")

    # Network section
    click.echo("")
    click.echo(click.style("Network & Monitoring", fg="cyan", bold=True))
    
    conn_raw = status_data.get("ConnectionStatus", "")
    conn_str = "Connected" if conn_raw == "901" else f"Disconnected ({conn_raw})"
    conn_color = "green" if conn_raw == "901" else "red"
    click.echo(f"  Connection:       {click.style(conn_str, fg=conn_color, bold=True)}")
    
    provider_name = plmn.get("FullName") or plmn.get("ShortName") or "Glo"
    net_type = parse_net_type(status_data.get("CurrentNetworkTypeEx") or status_data.get("CurrentNetworkType"))
    click.echo(f"  Operator:         {provider_name} ({net_type})")
    
    bars = status_data.get("SignalIcon", "0")
    click.echo(f"  Signal Strength:  {render_signal_bars(bars)}")
    
    wifi_users = status_data.get("CurrentWifiUser", "0")
    click.echo(f"  Active Clients:   {wifi_users} connected")
    
    p_dns = status_data.get("PrimaryDns")
    s_dns = status_data.get("SecondaryDns")
    if p_dns or s_dns:
        click.echo(f"  DNS Servers:      {p_dns or 'N/A'} / {s_dns or 'N/A'}")

@main.command()
@click.pass_obj
def traffic(client: GloClient):
    """Show real-time and historical bandwidth statistics."""
    try:
        t_data = client.get_traffic_statistics()
        m_data = client.get_month_statistics()
    except GloError as e:
        raise click.ClickException(str(e))

    click.echo(click.style("Live Bandwidth", fg="cyan", bold=True))
    down_rate = format_rate(t_data.get("CurrentDownloadRate", 0))
    up_rate = format_rate(t_data.get("CurrentUploadRate", 0))
    click.echo(f"  Download Speed:   {click.style(down_rate, fg='green', bold=True)}")
    click.echo(f"  Upload Speed:     {click.style(up_rate, fg='blue', bold=True)}")

    click.echo("")
    click.echo(click.style("Current Session", fg="cyan", bold=True))
    conn_time = format_duration(t_data.get("CurrentConnectTime", 0))
    cur_down = format_bytes(t_data.get("CurrentDownload", 0))
    cur_up = format_bytes(t_data.get("CurrentUpload", 0))
    click.echo(f"  Duration:         {conn_time}")
    click.echo(f"  Downloaded:       {cur_down}")
    click.echo(f"  Uploaded:         {cur_up}")

    click.echo("")
    click.echo(click.style("Monthly & All-Time Usage", fg="cyan", bold=True))
    m_down = format_bytes(m_data.get("CurrentMonthDownload", 0))
    m_up = format_bytes(m_data.get("CurrentMonthUpload", 0))
    day_used = format_bytes(m_data.get("CurrentDayUsed", 0))
    tot_down = format_bytes(t_data.get("TotalDownload", 0))
    tot_up = format_bytes(t_data.get("TotalUpload", 0))
    
    click.echo(f"  Today Used:       {day_used}")
    click.echo(f"  This Month:       {m_down} down / {m_up} up")
    click.echo(f"  All-Time Total:   {tot_down} down / {tot_up} up")

@main.group(invoke_without_command=True)
@click.pass_context
def net(ctx):
    """Network-mode (bearer preference) and cellular data switch commands."""
    if ctx.invoked_subcommand is None:
        client: GloClient = ctx.obj
        try:
            net_info = client.get_net_mode()
            enabled = client.get_mobile_dataswitch()
            plmn = client.get_net_plmn()
            status_data = client.get_monitoring_status()
        except GloError as e:
            raise click.ClickException(str(e))
        
        switch_str = click.style("Enabled (ON)", fg="green", bold=True) if enabled else click.style("Disabled (OFF)", fg="red", bold=True)
        provider = plmn.get("FullName") or "Glo"
        net_type = parse_net_type(status_data.get("CurrentNetworkTypeEx"))
        mode_friendly = click.style(net_info["friendly"], fg="cyan", bold=True)
        
        click.echo(f"Configured mode : {mode_friendly} ({net_info['configured']})")
        click.echo(f"Current network : {provider} ({net_type})")
        click.echo(f"Mobile Data     : {switch_str}")

@net.command("get")
@click.pass_obj
def net_get(client: GloClient):
    """Show the configured network mode."""
    try:
        net_info = client.get_net_mode()
        plmn = client.get_net_plmn()
        status_data = client.get_monitoring_status()
    except GloError as e:
        raise click.ClickException(str(e))
    
    provider = plmn.get("FullName") or "Glo"
    net_type = parse_net_type(status_data.get("CurrentNetworkTypeEx"))
    click.echo(f"Configured mode : {net_info['friendly']} ({net_info['configured']})")
    click.echo(f"Current network : {provider} ({net_type})")

@net.command("set")
@click.argument("mode", type=click.Choice(sorted(BEARER_MAP.keys())))
@click.pass_obj
def net_set(client: GloClient, mode: str):
    """Set network mode: auto|lte|4g|4g3g|wcdma|3g|gsm|2g."""
    try:
        confirm = client.set_net_mode(mode)
        click.echo(f"OK — set to {mode}; router now reports {confirm['friendly']} ({confirm['configured']})")
    except GloError as e:
        raise click.ClickException(str(e))

@net.command("on")
@click.pass_obj
def net_on(client: GloClient):
    """Enable mobile cellular data."""
    try:
        res = client.set_mobile_dataswitch(True)
        if res.get("response") == "OK":
            click.echo(click.style("Cellular data enabled successfully.", fg="green"))
        else:
            click.echo(f"Response: {res}")
    except GloError as e:
        raise click.ClickException(str(e))

@net.command("off")
@click.pass_obj
def net_off(client: GloClient):
    """Disable mobile cellular data."""
    try:
        res = client.set_mobile_dataswitch(False)
        if res.get("response") == "OK":
            click.echo(click.style("Cellular data disabled successfully.", fg="yellow"))
        else:
            click.echo(f"Response: {res}")
    except GloError as e:
        raise click.ClickException(str(e))

# --- SMS Commands ---
@main.group()
def sms():
    """Manage router SMS inbox and messages."""
    pass

@sms.command("count")
@click.pass_obj
def sms_count(client: GloClient):
    """Show SMS inbox count, unread count, and capacity."""
    try:
        counts = client.get_sms_count()
    except GloError as e:
        raise click.ClickException(str(e))

    unread = counts.get("LocalUnread", "0")
    inbox = counts.get("LocalInbox", "0")
    max_cap = counts.get("LocalMax", "500")

    click.echo(click.style("SMS Storage Status", fg="cyan", bold=True))
    click.echo(f"  Unread Messages:  {click.style(str(unread), fg='yellow' if int(unread or 0) > 0 else 'green', bold=True)}")
    click.echo(f"  Inbox Messages:   {inbox}")
    click.echo(f"  Storage Capacity: {inbox} / {max_cap}")

@sms.command("list")
@click.option("--limit", default=20, show_default=True, help="Number of messages to display")
@click.pass_obj
def sms_list(client: GloClient, limit: int):
    """Show the inbox, newest first."""
    try:
        msgs = client.get_sms_list(page_index=1, read_count=limit)
    except GloError as e:
        raise click.ClickException(str(e))

    if not msgs:
        click.echo("(no messages in inbox)")
        return

    click.echo(click.style(f"SMS Inbox ({len(msgs)} messages)", fg="cyan", bold=True))
    for m in msgs:
        status_tag = click.style("* ", fg="yellow", bold=True) if m["unread"] else "  "
        id_str = click.style(f"[{m['id']}]", fg="blue")
        sender_str = click.style(f"{m['phone']:<15}", fg="green", bold=True)
        date_str = click.style(f"{m['date']}", fg="white", dim=True)
        click.echo(f"{status_tag}{id_str} {sender_str} {date_str}")
        for line in m["content"].splitlines():
            click.echo(f"     {line}")
        click.echo("")

@sms.command("send")
@click.argument("number")
@click.argument("text")
@click.pass_obj
def sms_send(client: GloClient, number: str, text: str):
    """Send an SMS via the router (e.g. glorouter sms send 08051234567 "Hello")."""
    try:
        res = client.send_sms(number, text)
        if res.get("response") == "OK":
            click.echo(click.style(f"SMS sent successfully to {number}!", fg="green"))
        else:
            click.echo(f"Response: {res}")
    except GloError as e:
        raise click.ClickException(str(e))

@sms.command("rm")
@click.argument("ids", nargs=-1, required=True)
@click.pass_obj
def sms_rm(client: GloClient, ids: tuple[str, ...]):
    """Delete messages permanently by ID (e.g. glorouter sms rm 40041 40040)."""
    try:
        client.delete_sms(list(ids))
        click.echo(click.style(f"Deleted {len(ids)} message(s) successfully.", fg="green"))
    except GloError as e:
        raise click.ClickException(str(e))

# --- USSD Commands ---
@main.group()
def ussd():
    """Send USSD codes and manage saved ones."""
    pass

@ussd.command("list")
def ussd_list():
    """List saved USSD codes."""
    codes = ussd_store.load_codes()
    if not codes:
        click.echo("(no saved codes)")
        return
    width = max(len(c["label"]) for c in codes)
    for c in codes:
        click.echo(f"  {c['label']:<{width}}  {c['code']}")

@ussd.command("save")
@click.argument("label")
@click.argument("code")
def ussd_save(label: str, code: str):
    """Save a USSD code under a friendly label."""
    ussd_store.save_code(label, code)
    click.echo(f"Saved '{label}': {code}")

@ussd.command("rm")
@click.argument("label")
def ussd_rm(label: str):
    """Remove a saved USSD code by label."""
    if ussd_store.remove_code(label):
        click.echo(f"Removed '{label}'")
    else:
        raise click.ClickException(f"No saved code labelled '{label}'")

@ussd.command("send")
@click.argument("code")
@click.pass_obj
def ussd_send(client: GloClient, code: str):
    """Send a USSD code (e.g. glorouter ussd send "*310#")."""
    try:
        click.echo(f"Sending USSD code {code}...")
        res = client.ussd_send(code)
        click.echo(click.style("\nUSSD Response:", fg="green", bold=True))
        click.echo(res)
    except Exception as e:
        raise click.ClickException(str(e))

@ussd.command("run")
@click.argument("label")
@click.pass_obj
def ussd_run(client: GloClient, label: str):
    """Run a saved USSD code by label."""
    match = next((c for c in ussd_store.load_codes() if c["label"].lower() == label.strip().lower()), None)
    if match is None:
        raise click.ClickException(f"No saved code labelled '{label}'")
    try:
        click.echo(f"Running '{match['label']}' ({match['code']})...")
        res = client.ussd_send(match["code"])
        click.echo(click.style("\nUSSD Response:", fg="green", bold=True))
        click.echo(res)
    except Exception as e:
        raise click.ClickException(str(e))

# --- Config Initialization ---
@main.command("init-config")
@click.option("--host", default=DEFAULT_HOST, show_default=True)
@click.option("--username", default=DEFAULT_USERNAME, show_default=True)
@click.password_option(confirmation_prompt=False, help="Router admin password")
def init_config(host: str, username: str, password: str):
    """Write ~/.config/glorouter/config (chmod 600)."""
    path = config_path()
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        content = f"GLO_HOST={host}\nGLO_USERNAME={username}\nGLO_PASSWORD={password}\n"
        fd = os.open(path, os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w") as f:
            f.write(content)
    except OSError as exc:
        raise click.ClickException(f"Could not write {path}: {exc}")
    click.echo(f"Wrote {path}")

# --- Service Management ---
@main.group("service")
def service():
    """Manage the dashboard systemd background service."""
    pass

@service.command("install")
@click.option("--host", default=service_mod.DEFAULT_BIND, show_default=True)
@click.option("--port", default=service_mod.DEFAULT_PORT, show_default=True)
def service_install(host: str, port: int):
    """Install and start the glorouter systemd service."""
    try:
        path = service_mod.install(bind_host=host, port=port)
        click.echo(f"Installed and started systemd service at {path}")
    except service_mod.ServiceError as exc:
        raise click.ClickException(str(exc))

@service.command("status")
def service_status():
    """Show status of the systemd service."""
    click.echo(service_mod.status())

@service.command("restart")
def service_restart():
    """Restart the systemd service."""
    try:
        service_mod.restart()
        click.echo("Restarted glorouter-web.service")
    except service_mod.ServiceError as exc:
        raise click.ClickException(str(exc))

@service.command("uninstall")
def service_uninstall():
    """Stop, disable, and remove the systemd service."""
    try:
        service_mod.uninstall()
        click.echo("Uninstalled glorouter-web.service")
    except service_mod.ServiceError as exc:
        raise click.ClickException(str(exc))

@service.command("logs")
@click.option("-n", "--lines", default=50, show_default=True, help="Number of journal lines")
def service_logs(lines: int):
    """View recent systemd service logs."""
    click.echo(service_mod.logs(lines=lines))

@service.command("print-artifact")
@click.option("--host", default=service_mod.DEFAULT_BIND, show_default=True)
@click.option("--port", default=service_mod.DEFAULT_PORT, show_default=True)
def service_print_artifact(host: str, port: int):
    """Print the systemd unit file content."""
    click.echo(service_mod.render_systemd_service(host, port))

# --- Passthrough & Serve ---
@main.command()
@click.argument("endpoint")
@click.pass_obj
def get(client: GloClient, endpoint: str):
    """Raw GET request to an endpoint."""
    if not endpoint.startswith("/"):
        endpoint = "/" + endpoint
    try:
        res = client.get(endpoint)
        click.echo(json.dumps(res, indent=2))
    except GloError as e:
        raise click.ClickException(str(e))

@main.command()
@click.option("--host", default="127.0.0.1", show_default=True, help="Host to bind to")
@click.option("--port", default=8464, show_default=True, help="Port to bind to")
@click.pass_obj
def serve(client: GloClient, host: str, port: int):
    """Serve the local web dashboard."""
    try:
        import uvicorn
        from glorouter.web.app import app
        
        app.state.client = client
        click.echo(f"Starting GloRouter dashboard on http://{host}:{port}")
        uvicorn.run(app, host=host, port=port, log_level="warning")
    except ImportError as e:
        raise click.ClickException(f"Failed to start web server: {e}")

if __name__ == "__main__":
    main()
