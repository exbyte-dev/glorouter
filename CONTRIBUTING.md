# Contributing to glorouter

## Development setup

To work on `glorouter`:

```bash
python3 -m venv .venv
source .venv/bin/activate
pip install -e ".[dev]"
glorouter --help
```

## Architecture in one paragraph

`glorouter/client.py` (`GloClient`) is the only component that knows the Huawei HiLink protocol: SCRAM-SHA256 login with reversed HMAC order, sequential verification token queueing (`#` delimited header tokens), single-admin session concurrency (`108005`), session caching, and the SMS/USSD polling loops. Three layers sit on top: `glorouter/cli.py` (Click commands), `glorouter/web/app.py` (FastAPI app serving the offline dashboard), and `glorouter/service.py` (systemd user autostart service).

See **[docs/protocol.md](docs/protocol.md)** for protocol-level details.

## Web Dashboard JSON API

```
GET    /api/status                GET    /api/traffic
GET    /api/net                   POST   /api/net             {"mode": "lte"} or {"enabled": true}
GET    /api/speedtest/config      GET    /api/sms
POST   /api/sms/send              {"number": "121", "text": "hi"}
POST   /api/sms/delete            {"ids": ["40041"]}
GET    /api/ussd/codes            POST   /api/ussd/codes      {"label": "Balance", "code": "*310#"}
DELETE /api/ussd/codes            {"label": "Balance"}
POST   /api/ussd/send             {"code": "*310#"}
```
