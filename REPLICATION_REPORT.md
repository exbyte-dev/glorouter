# GloRouter: Project Status & Replication Report

**Date:** 2026-08-30  
**Target Device:** HUAWEI 4G Router 2 (Model: `B311-221`, Provider: Glo Nigeria)  
**Reference Project:** `zltrouter` (`/home/exbyte/codes/mine/zltrouter`)  
**Workspace:** `/home/exbyte/codes/mine/glorouter`

---

## 1. Executive Summary

This project replicates the developer experience of `zltrouter` (a CLI tool and lightweight dashboard for ZTE routers) for the **Glo LTE router** (a Huawei HiLink B311-221).

Unlike ZTE routers which use JSON over `/reqproc/proc_get` and `proc_post`, Huawei HiLink routers use an **XML REST API** guarded by dynamic tokens (`SesInfo` and `TokInfo`). 

The baseline Python library, authentication engine, CLI, and FastAPI web dashboard are now implemented and operational. This document captures the reverse-engineered endpoints, current status, and the roadmap required to achieve full parity with `zltrouter`.

---

## 2. Reverse-Engineered Architecture & Auth

### Authentication & Token Lifecycle
1. **Initial Handshake:** `GET /api/webserver/SesTokInfo` returns `<SesInfo>` and `<TokInfo>`.
2. **Session Identification:** `<SesInfo>` must be passed as `Cookie: SessionID=...`.
3. **CSRF Header:** `<TokInfo>` must be passed as `__RequestVerificationToken: ...`.
4. **Password Hashing:**
   ```python
   step1 = base64.b64encode(hashlib.sha256(password.encode()).hexdigest().encode()).decode()
   hashed = base64.b64encode(hashlib.sha256((username + step1 + token).encode()).hexdigest().encode()).decode()
   ```
5. **Login Endpoint:** `POST /api/user/login` with XML payload:
   ```xml
   <?xml version="1.0" encoding="UTF-8"?>
   <request>
     <Username>admin</Username>
     <Password>{hashed}</Password>
     <password_type>4</password_type>
   </request>
   ```
6. **Key Finding (`108003`):** If the router returns `<error><code>108003</code></error>`, this is `ERROR_LOGIN_ALREADY_LOGIN`. The router is already authenticated. The client extracts the fresh `__requestverificationtoken` from the response headers and continues cleanly.

---

## 3. Verified Endpoints on Huawei B311-221

| Endpoint | Method | Status | Purpose & Fields |
|---|---|---|---|
| `/api/webserver/SesTokInfo` | GET | ✅ Verified | Session ID & Token handshake |
| `/api/user/state-login` | GET | ✅ Verified | Auth state check (`State: -1` logged out, `0` logged in) |
| `/api/user/login` | POST | ✅ Verified | Authenticates using double SHA256 base64 |
| `/api/monitoring/status` | GET | ✅ Verified | `ConnectionStatus` (901=Connected), `SignalIcon` (0-5), `CurrentNetworkTypeEx` (101=LTE), `CurrentWifiUser` (Active WiFi clients), `PrimaryDns`, `SecondaryDns` |
| `/api/device/basic_information` | GET | ✅ Verified | `devicename` (`B311-221`), `spreadname_en` (`HUAWEI 4G Router 2`), `classify` (`cpe`) |
| `/api/monitoring/traffic-statistics` | GET | ✅ Verified | `CurrentDownloadRate`, `CurrentUploadRate`, `CurrentUpload`, `CurrentDownload`, `TotalUpload`, `TotalDownload`, `TotalConnectTime` |
| `/api/monitoring/month_statistics` | GET | ✅ Verified | `CurrentMonthDownload`, `CurrentMonthUpload`, `MonthDuration`, `CurrentDayUsed` |
| `/api/net/current-plmn` | GET | ✅ Verified | Network provider (`FullName: "Glo"`, `Numeric: "62150"`, `Rat: "7"`) |
| `/api/dialup/mobile-dataswitch` | GET / POST | ✅ Verified | Data toggle (`<dataswitch>1</dataswitch>` or `0`) |
| `/api/sms/sms-count` | GET | ✅ Verified | `LocalUnread` (24), `LocalInbox` (40), `LocalMax` (500) |
| `/api/sms/send-sms` | POST | ✅ Verified | Send SMS messages |
| `/api/device/information` | GET | ❌ `100003` | *Unsupported on this firmware build (fallback to `basic_information`)* |
| `/api/net/net-mode` | GET / POST | ❌ `100003` | *Unsupported on this firmware build* |
| `/api/ussd/status` | GET | ❌ `100003` | *Unsupported on this firmware build* |

---

## 4. Current Implementation State

The repository contains:
- **`glorouter/client.py`**: `GloClient` managing sessions, token rotation, XML requests, and `.env` credentials (`PASSWORD`).
- **`glorouter/cli.py`**: Click CLI exposing:
  - `glorouter status`: Shows connection and signal details.
  - `glorouter get <endpoint>`: Raw passthrough for querying any router endpoint.
  - `glorouter serve`: Hosts the web dashboard on port `8464`.
- **`glorouter/web/`**: FastAPI backend + vanilla CSS/JS dashboard featuring glassmorphism, animated background blobs, live status polling, and SMS composition.

---

## 5. Roadmap: Features Left to Replicate `zltrouter`

### Phase 1: Status & Info Polish
- [x] **Fix `status` Device Info:** Updated `client.py` and `cli.py` to read `/api/system/deviceinfo` and fallback to `/api/device/basic_information`. Device Name (`B311-221`), Model (`HUAWEI 4G Router 2`), Hardware Version, and Uptime display properly.
- [x] **Display Connected Clients:** Added `CurrentWifiUser` (e.g. `2 connected`) to `glorouter status`.

### Phase 2: Bandwidth & Traffic Statistics (`glorouter traffic`)
- [x] **CLI Command `glorouter traffic`:**
  - Prints live download & upload speed (KB/s or MB/s).
  - Prints current session duration, downloaded volume, and uploaded volume.
  - Prints today's usage, monthly usage, and all-time total volume.
- [ ] **Dashboard Traffic Tiles:** Add real-time upload/download speedometers and total data consumption cards.

### Phase 3: Cellular Data Switch (`glorouter net`)
- [x] **CLI Commands:**
  - `glorouter net`: Shows current data switch state (Enabled / Disabled) and Operator / Mode (`Glo (4G LTE)`).
  - `glorouter net on`: POST `<request><dataswitch>1</dataswitch></request>` to `/api/dialup/mobile-dataswitch`.
  - `glorouter net off`: POST `<request><dataswitch>0</dataswitch></request>` to `/api/dialup/mobile-dataswitch`.
- [ ] **Dashboard Toggle:** Add a one-click cellular disconnect/reconnect switch.

### Phase 4: Full SMS Inbox & Management (`glorouter sms`)
- [x] **CLI Commands:**
  - `glorouter sms count`: Shows inbox count, unread count, and capacity.
  - `glorouter sms send <phone> <text>`: Sends outgoing SMS via `/api/sms/send-sms`.
  - [ ] `glorouter sms list [--limit 20]`: Inbox message list (requires session auth).
  - [ ] `glorouter sms rm <id>`: Delete message.
- [ ] **Dashboard Bulk Actions:** Select all, mark read, and delete messages inline.

### Phase 5: Dashboard Extras (Parity with `zlt serve`)
- [ ] **Walk-Test Signal Strip:** 15-minute rolling canvas line chart tracking signal bar variations while moving the router.
- [ ] **In-Browser Speed Test:** Cloudflare CORS speed test integration measuring download/upload/latency without external dependencies:
  - Download: `https://speed.cloudflare.com/__down?bytes=...`
  - Upload: `https://speed.cloudflare.com/__up`
- [ ] **Polling Interval Selector:** Toggle polling rate between 1s, 3s, 10s, or Pause.

### Phase 6: System Service (`glorouter service`)
- [ ] **Systemd Service Setup:** Implement `glorouter service install` to generate and enable `~/.config/systemd/user/glorouter.service` so the dashboard auto-starts on login.

---

## 6. How to Run & Test Today

```bash
# 1. Activate environment
source .venv/bin/activate

# 2. Check router status
glorouter status

# 3. Query raw verified endpoints
glorouter get /api/monitoring/traffic-statistics
glorouter get /api/sms/sms-count

# 4. Start Web Dashboard
glorouter serve
# Open http://127.0.0.1:8464 in browser
```
