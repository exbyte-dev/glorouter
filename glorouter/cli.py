import json
import click
from glorouter.client import GloClient, GloError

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
    ctx.obj = GloClient()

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
    """Manage cellular network and data switch."""
    if ctx.invoked_subcommand is None:
        client: GloClient = ctx.obj
        try:
            enabled = client.get_mobile_dataswitch()
            plmn = client.get_net_plmn()
            status_data = client.get_monitoring_status()
        except GloError as e:
            raise click.ClickException(str(e))
        
        switch_str = click.style("Enabled (ON)", fg="green", bold=True) if enabled else click.style("Disabled (OFF)", fg="red", bold=True)
        provider = plmn.get("FullName") or "Glo"
        net_type = parse_net_type(status_data.get("CurrentNetworkTypeEx"))
        
        click.echo(f"Mobile Data:      {switch_str}")
        click.echo(f"Network Operator: {provider} ({net_type})")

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

@sms.command("send")
@click.argument("phone")
@click.argument("message")
@click.pass_obj
def sms_send(client: GloClient, phone: str, message: str):
    """Send an SMS via the router (e.g. glorouter sms send 08051234567 "Hello")."""
    try:
        res = client.send_sms(phone, message)
        if res.get("response") == "OK":
            click.echo(click.style(f"SMS sent successfully to {phone}!", fg="green"))
        else:
            click.echo(f"Response: {res}")
    except GloError as e:
        raise click.ClickException(str(e))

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
@click.option("--host", default="127.0.0.1", help="Host to bind to")
@click.option("--port", default=8464, help="Port to bind to")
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
