from fastapi import FastAPI, Request, HTTPException
from fastapi.staticfiles import StaticFiles
from fastapi.responses import HTMLResponse
import os
from pydantic import BaseModel

app = FastAPI(title="GloRouter Dashboard")

# The CLI serve command will attach the GloClient to app.state.client

# Mount static files
static_dir = os.path.join(os.path.dirname(__file__), "static")
app.mount("/static", StaticFiles(directory=static_dir), name="static")

@app.get("/", response_class=HTMLResponse)
async def get_index():
    with open(os.path.join(static_dir, "index.html"), "r") as f:
        return HTMLResponse(content=f.read())

@app.get("/api/status")
async def get_status(request: Request):
    client = request.app.state.client
    try:
        status_res = client.get("/api/monitoring/status")
        info_res = client.get("/api/device/information")
        signal_res = client.get("/api/device/signal")
        return {
            "status": status_res.get("response", {}),
            "info": info_res.get("response", {}),
            "signal": signal_res.get("response", {})
        }
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))

@app.get("/api/sms")
async def get_sms(request: Request):
    client = request.app.state.client
    try:
        req_data = {
            "PageIndex": 1,
            "ReadCount": 20,
            "BoxType": 1,
            "SortType": 0,
            "Ascending": 0,
            "UnreadPreferred": 1
        }
        res = client.post("/api/sms/sms-list", data=req_data)
        messages = res.get("response", {}).get("Messages", {}).get("Message", [])
        if isinstance(messages, dict):
            messages = [messages]
        return {"messages": messages}
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))

class SmsSendRequest(BaseModel):
    phone: str
    content: str

@app.post("/api/sms/send")
async def send_sms(request: Request, sms: SmsSendRequest):
    client = request.app.state.client
    try:
        import datetime
        now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        req_data = {
            "Index": -1,
            "Phones": {"Phone": sms.phone},
            "Sca": "",
            "Content": sms.content,
            "Length": len(sms.content),
            "Reserved": 1,
            "Date": now
        }
        res = client.post("/api/sms/send-sms", data=req_data)
        return {"success": True, "response": res.get("response", {})}
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))
