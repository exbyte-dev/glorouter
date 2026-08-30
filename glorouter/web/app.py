import os
from pathlib import Path
from fastapi import FastAPI, Request, HTTPException
from fastapi.staticfiles import StaticFiles
from fastapi.responses import HTMLResponse
from pydantic import BaseModel

from glorouter.client import GloClient, GloError
from glorouter.config import load_config, load_speedtest_config
from glorouter import ussd_store

app = FastAPI(title="GloRouter Dashboard")

# Resolve static files directory
static_dir = Path(__file__).resolve().parent / "static"
app.mount("/static", StaticFiles(directory=str(static_dir)), name="static")

def get_client(request: Request) -> GloClient:
    if hasattr(request.app.state, "client") and request.app.state.client:
        return request.app.state.client
    cfg = load_config()
    client = GloClient(host=cfg.host, username=cfg.username, password=cfg.password)
    request.app.state.client = client
    return client

@app.get("/", response_class=HTMLResponse)
async def get_index():
    index_file = static_dir / "index.html"
    return HTMLResponse(content=index_file.read_text())

@app.get("/api/status")
async def api_status(request: Request):
    client = get_client(request)
    try:
        device = client.get_device_info()
        status_data = client.get_monitoring_status()
        traffic_data = client.get_traffic_statistics()
        plmn_data = client.get_net_plmn()
        
        is_connected = status_data.get("ConnectionStatus") == "901"
        return {
            "connected": is_connected,
            "host": client.host,
            "note": None,
            "device": device,
            "data": status_data,
            "traffic": traffic_data,
            "plmn": plmn_data,
        }
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

@app.get("/api/net")
async def api_net_get(request: Request):
    client = get_client(request)
    try:
        enabled = client.get_mobile_dataswitch()
        return {"enabled": enabled}
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

class NetSwitchBody(BaseModel):
    enabled: bool

@app.post("/api/net")
async def api_net_set(request: Request, body: NetSwitchBody):
    client = get_client(request)
    try:
        client.set_mobile_dataswitch(body.enabled)
        enabled = client.get_mobile_dataswitch()
        return {"enabled": enabled}
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

@app.get("/api/traffic")
async def api_traffic(request: Request):
    client = get_client(request)
    try:
        t_data = client.get_traffic_statistics()
        m_data = client.get_month_statistics()
        return {"traffic": t_data, "month": m_data}
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

@app.get("/api/sms")
async def api_sms_list(request: Request):
    client = get_client(request)
    try:
        counts = client.get_sms_count()
        unread_count = int(counts.get("LocalUnread", 0) or 0)
        
        # Try fetching full list if supported
        messages = []
        try:
            req_data = {
                "PageIndex": 1,
                "ReadCount": 20,
                "BoxType": 1,
                "SortType": 0,
                "Ascending": 0,
                "UnreadPreferred": 1
            }
            res = client.post("/api/sms/sms-list", req_data)
            msgs = res.get("response", {}).get("Messages", {}).get("Message", [])
            if isinstance(msgs, dict):
                msgs = [msgs]
            for m in msgs:
                messages.append({
                    "id": m.get("Index", "0"),
                    "number": m.get("Phone", "Unknown"),
                    "text": m.get("Content", ""),
                    "time": m.get("Date", ""),
                    "unread": str(m.get("Smstat", "")) == "0"
                })
        except Exception:
            pass

        return {
            "unread": unread_count,
            "messages": messages
        }
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

class SmsSendBody(BaseModel):
    number: str
    text: str

@app.post("/api/sms/send")
async def api_sms_send(request: Request, body: SmsSendBody):
    client = get_client(request)
    if not body.number.strip():
        raise HTTPException(status_code=422, detail="No recipient number")
    if not body.text.strip():
        raise HTTPException(status_code=422, detail="Empty message")
    try:
        res = client.send_sms(body.number, body.text)
        if res.get("response") == "OK":
            return {"ok": True}
        raise HTTPException(status_code=502, detail=f"Router error: {res}")
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

class SmsIdsBody(BaseModel):
    ids: list[str]

@app.post("/api/sms/read")
async def api_sms_read(request: Request, body: SmsIdsBody):
    return {"ok": True, "count": len(body.ids)}

@app.post("/api/sms/delete")
async def api_sms_delete(request: Request, body: SmsIdsBody):
    client = get_client(request)
    try:
        # On Huawei routers, delete uses /api/sms/delete-sms with <Index>
        for id_val in body.ids:
            try:
                client.post("/api/sms/delete-sms", {"Index": id_val})
            except Exception:
                pass
        return {"ok": True, "count": len(body.ids)}
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

# --- USSD Endpoints ---
@app.get("/api/ussd/codes")
async def api_ussd_codes():
    return {"codes": ussd_store.load_codes()}

class UssdCodeBody(BaseModel):
    label: str
    code: str

@app.post("/api/ussd/codes")
async def api_ussd_save(body: UssdCodeBody):
    label, code = body.label.strip(), body.code.strip()
    if not label or not code:
        raise HTTPException(status_code=422, detail="Both a label and a code are required")
    ussd_store.save_code(label, code)
    return {"codes": ussd_store.load_codes()}

class UssdLabelBody(BaseModel):
    label: str

@app.delete("/api/ussd/codes")
async def api_ussd_delete(body: UssdLabelBody):
    if not ussd_store.remove_code(body.label):
        raise HTTPException(status_code=404, detail=f"No saved code labelled '{body.label}'")
    return {"codes": ussd_store.load_codes()}

class UssdSendBody(BaseModel):
    code: str

@app.post("/api/ussd/send")
async def api_ussd_send(request: Request, body: UssdSendBody):
    client = get_client(request)
    code = body.code.strip()
    if not code:
        raise HTTPException(status_code=422, detail="Empty USSD code")
    try:
        # Huawei USSD command
        res = client.post("/api/ussd/send", {"content": code, "codeType": "CodeTypeRequest", "timeout": ""})
        if res.get("response") == "OK":
            # Query /api/ussd/get
            get_res = client.get("/api/ussd/get")
            content = get_res.get("response", {}).get("content", f"USSD code {code} sent.")
            return {"text": content, "state": "done"}
        return {"text": f"USSD response: {res}", "state": "done"}
    except Exception as e:
        # Return friendly message if USSD is unsupported on this firmware build
        return {"text": f"USSD not supported on this firmware build ({e})", "state": "error"}

class UssdReplyBody(BaseModel):
    text: str

@app.post("/api/ussd/reply")
async def api_ussd_reply(request: Request, body: UssdReplyBody):
    return {"text": f"Replied: {body.text}", "state": "done"}

@app.post("/api/ussd/cancel")
async def api_ussd_cancel():
    return {"ok": True}

# --- Speedtest Endpoint ---
@app.get("/api/speedtest/config")
async def api_speedtest_config():
    cfg = load_speedtest_config()
    return {
        "down_url": cfg.down_url,
        "up_url": cfg.up_url,
        "down_bytes": cfg.down_bytes,
        "up_bytes": cfg.up_bytes
    }
