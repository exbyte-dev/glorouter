import os
import time
import html
import hashlib
import hmac
import secrets
from pathlib import Path
from dotenv import load_dotenv, find_dotenv
import httpx
import xmltodict

class GloError(Exception):
    pass

BEARER_MAP: dict[str, str] = {
    "auto": "00",
    "lte": "03",
    "4g": "03",
    "4g3g": "0302",
    "wcdma": "02",
    "3g": "02",
    "gsm": "01",
    "2g": "01",
}

BEARER_REVERSE: dict[str, str] = {
    "00": "auto",
    "03": "lte",
    "0302": "4g3g",
    "02": "wcdma",
    "01": "gsm",
}

class GloClient:
    def __init__(self, host="192.168.8.1", username="admin", password=None):
        load_dotenv(find_dotenv(usecwd=True))
        if host.startswith("http://") or host.startswith("https://"):
            self.base_url = host.rstrip("/")
            self.host = host.split("://", 1)[1].rstrip("/")
        else:
            self.host = host.rstrip("/")
            self.base_url = f"http://{self.host}"
        
        self.username = username
        self.password = password or os.getenv("PASSWORD") or os.getenv("GLO_PASSWORD")
        self._client = httpx.Client(base_url=self.base_url)
        self.session_id = None
        self.tokens = []
        self.is_authenticated = False
        self._load_session()

    def _save_session(self):
        try:
            from glorouter.config import session_path
            p = session_path()
            p.parent.mkdir(parents=True, exist_ok=True)
            payload = {
                "host": self.host,
                "session_id": self.session_id,
                "tokens": self.tokens,
                "is_authenticated": self.is_authenticated,
                "ts": int(time.time()),
            }
            tmp = p.with_suffix(".tmp")
            tmp.write_text(json.dumps(payload))
            tmp.replace(p)
        except Exception:
            pass

    def _load_session(self):
        try:
            from glorouter.config import session_path
            p = session_path()
            if not p.exists():
                return
            content = p.read_text().strip()
            if not content:
                return
            payload = json.loads(content)
            if payload.get("host") != self.host:
                return
            if time.time() - payload.get("ts", 0) > 240:
                return
            self.session_id = payload.get("session_id")
            self.tokens = payload.get("tokens", [])
            self.is_authenticated = payload.get("is_authenticated", False)
            if self.session_id:
                self._client.cookies.set("SessionID", self.session_id)
        except Exception:
            pass

    def _refresh_tokens(self):
        try:
            res = self._client.get("/api/webserver/SesTokInfo")
            if res.status_code == 200:
                d = xmltodict.parse(res.text).get("response", {})
                self.session_id = d.get("SesInfo")
                tok_str = d.get("TokInfo", "")
                self.tokens = [t for t in tok_str.split("#") if t]
                if self.session_id:
                    self._client.cookies.set("SessionID", self.session_id)
        except Exception as e:
            raise GloError(f"Failed to connect to router at {self.base_url}: {e}")

    def _update_tokens(self, res: httpx.Response):
        for h in ["__requestverificationtokenone", "__requestverificationtokentwo", "__requestverificationtoken"]:
            if h in res.headers:
                new_toks = [t for t in res.headers[h].split("#") if t]
                self.tokens.extend(new_toks)
        if "SessionID" in res.cookies:
            self.session_id = res.cookies["SessionID"]
            self._client.cookies.set("SessionID", self.session_id)
        self._save_session()

    def _next_token(self) -> str:
        if not self.tokens:
            self._refresh_tokens()
        return self.tokens.pop(0) if self.tokens else ""

    def login(self):
        """Authenticates with the router using SCRAM-SHA256."""
        if not self.password:
            raise GloError("Router password not configured.")
        
        self._refresh_tokens()
        first_nonce = secrets.token_hex(16)
        chal_xml = f'<?xml version="1.0" encoding="UTF-8"?><request><username>{self.username}</username><firstnonce>{first_nonce}</firstnonce><mode>1</mode></request>'
        
        self._client.headers["__RequestVerificationToken"] = self._next_token()
        res_chal = self._client.post("/api/user/challenge_login", data=chal_xml)
        self._update_tokens(res_chal)
        
        chal_d = self._parse_response(res_chal.text)
        if "error" in chal_d:
            code = str(chal_d["error"].get("code", ""))
            if code == "108005":
                raise GloError(
                    "Another session is currently logged into the router (e.g. in your browser at 192.168.8.1). "
                    "Huawei HiLink routers strictly allow only 1 active admin session at a time. "
                    "Please click 'Log Out' on the router web interface or close the browser tab, then retry."
                )
            raise GloError(f"Challenge login failed: {chal_d['error']}")

        resp_data = chal_d["response"]
        salt_bytes = bytes.fromhex(resp_data["salt"])
        iterations = int(resp_data["iterations"])
        server_nonce = resp_data["servernonce"]
        auth_msg = f"{first_nonce},{server_nonce},{server_nonce}"

        # SCRAM SHA256 (Huawei router implementation passes saltPwd as message, Client Key as key)
        spwd = hashlib.pbkdf2_hmac("sha256", self.password.encode("utf-8"), salt_bytes, iterations, dklen=32)
        ckey = hmac.new(b"Client Key", spwd, hashlib.sha256).digest()
        skey = hashlib.sha256(ckey).digest()
        csig = hmac.new(auth_msg.encode("utf-8"), skey, hashlib.sha256).digest()
        cproof = bytes(a ^ b for a, b in zip(ckey, csig)).hex()

        auth_xml = f'<?xml version="1.0" encoding="UTF-8"?><request><clientproof>{cproof}</clientproof><finalnonce>{server_nonce}</finalnonce></request>'
        self._client.headers["__RequestVerificationToken"] = self._next_token()
        res_auth = self._client.post("/api/user/authentication_login", data=auth_xml)
        self._update_tokens(res_auth)

        auth_d = self._parse_response(res_auth.text)
        if "error" in auth_d:
            raise GloError(f"Authentication failed (check password): {auth_d['error']}")

        self.is_authenticated = True
        self._save_session()
        return True

    def ensure_auth(self):
        if not self.is_authenticated or not self.session_id or not self.tokens:
            self.login()

    def _dict_to_xml(self, data: dict, root_tag="request") -> str:
        xml = [f"<{root_tag}>"]
        for k, v in data.items():
            if isinstance(v, list):
                for item in v:
                    xml.append(f"<{k}>{html.escape(str(item))}</{k}>")
            else:
                xml.append(f"<{k}>{html.escape(str(v))}</{k}>")
        xml.append(f"</{root_tag}>")
        return "".join(xml)

    def _parse_response(self, text: str) -> dict:
        text = text.strip()
        if not text:
            return {}
        if text.startswith("{") or text.startswith("["):
            try:
                import json
                return json.loads(text)
            except Exception:
                pass
        try:
            return xmltodict.parse(text)
        except Exception:
            return {"raw": text}

    def get(self, endpoint: str, retried: bool = False) -> dict:
        self._client.headers["__RequestVerificationToken"] = self._next_token()
        res = self._client.get(endpoint)
        self._update_tokens(res)
        data = self._parse_response(res.text)

        if isinstance(data, dict) and "error" in data:
            code = str(data["error"].get("code", ""))
            if code in ["100003", "125001", "125002", "125003"] and not retried:
                self.login()
                return self.get(endpoint, retried=True)

        return data

    def post(self, endpoint: str, data: dict | str, retried: bool = False) -> dict:
        if isinstance(data, dict):
            xml_payload = self._dict_to_xml(data)
        else:
            xml_payload = data

        self._client.headers["__RequestVerificationToken"] = self._next_token()
        res = self._client.post(endpoint, data=xml_payload)
        self._update_tokens(res)
        resp_data = self._parse_response(res.text)

        if isinstance(resp_data, dict) and "error" in resp_data:
            code = str(resp_data["error"].get("code", ""))
            if code in ["100003", "125001", "125002", "125003"] and not retried:
                self.login()
                return self.post(endpoint, data, retried=True)

        return resp_data

    # --- Router Specific APIs ---
    def get_device_info(self) -> dict:
        res = self.get("/api/system/deviceinfo")
        if isinstance(res, dict) and "DeviceName" in res:
            return res
        basic = self.get("/api/device/basic_information")
        if "response" in basic:
            return basic["response"]
        return res

    def get_monitoring_status(self) -> dict:
        res = self.get("/api/monitoring/status")
        return res.get("response", {})

    def get_traffic_statistics(self) -> dict:
        res = self.get("/api/monitoring/traffic-statistics")
        return res.get("response", {})

    def get_month_statistics(self) -> dict:
        res = self.get("/api/monitoring/month_statistics")
        return res.get("response", {})

    def get_net_plmn(self) -> dict:
        res = self.get("/api/net/current-plmn")
        return res.get("response", {})

    def get_mobile_dataswitch(self) -> bool:
        res = self.get("/api/dialup/mobile-dataswitch")
        val = res.get("response", {}).get("dataswitch")
        return str(val) == "1"

    def set_mobile_dataswitch(self, enabled: bool) -> dict:
        val = "1" if enabled else "0"
        return self.post("/api/dialup/mobile-dataswitch", {"dataswitch": val})

    def get_net_mode(self) -> dict:
        res = self.get("/api/net/net-mode")
        d = res.get("response", {})
        mode_val = d.get("NetworkMode", "00")
        return {
            "configured": mode_val,
            "friendly": BEARER_REVERSE.get(mode_val, "unknown"),
            "raw": d
        }

    def set_net_mode(self, mode: str) -> dict:
        mode = mode.lower().strip()
        if mode not in BEARER_MAP:
            raise GloError(f"Unknown mode '{mode}' — expected one of {sorted(BEARER_MAP)}")
        target_val = BEARER_MAP[mode]
        cur = self.get_net_mode()
        cur_d = cur.get("raw", {})
        band = cur_d.get("NetworkBand", "2000000680380")
        lte_band = cur_d.get("LTEBand", "20000800C5")
        
        req_xml = f"<request><NetworkMode>{target_val}</NetworkMode><NetworkBand>{band}</NetworkBand><LTEBand>{lte_band}</LTEBand></request>"
        res = self.post("/api/net/net-mode", req_xml)
        if res.get("response") != "OK":
            raise GloError(f"Router rejected network mode change: {res}")
        return self.get_net_mode()

    def get_sms_count(self) -> dict:
        res = self.get("/api/sms/sms-count")
        return res.get("response", {})

    def get_sms_list(self, page_index: int = 1, read_count: int = 20) -> list[dict]:
        """Fetch real SMS messages from router inbox."""
        self.ensure_auth()
        req_xml = f"""<?xml version="1.0" encoding="UTF-8"?>
<request>
<PageIndex>{page_index}</PageIndex>
<ReadCount>{read_count}</ReadCount>
<BoxType>1</BoxType>
<SortType>0</SortType>
<Ascending>0</Ascending>
<UnreadPreferred>0</UnreadPreferred>
</request>"""
        res = self.post("/api/sms/sms-list", req_xml)
        msgs = res.get("response", {}).get("Messages", {}).get("Message", [])
        if isinstance(msgs, dict):
            msgs = [msgs]
        out = []
        for m in msgs:
            raw_content = m.get("Content", "") or ""
            out.append({
                "id": str(m.get("Index", "0")),
                "phone": str(m.get("Phone", "Unknown")),
                "content": html.unescape(raw_content),
                "date": str(m.get("Date", "")),
                "unread": str(m.get("Smstat", "")) == "0"
            })
        return out

    def send_sms(self, phone: str, message: str) -> dict:
        now_str = time.strftime("%Y-%m-%d %H:%M:%S")
        req_data = {
            "Index": "-1",
            "Phones": [phone],
            "Sca": "",
            "Content": message,
            "Length": len(message),
            "Reserved": "1",
            "Date": now_str
        }
        return self.post("/api/sms/send-sms", req_data)

    def delete_sms(self, indices: list[str] | str) -> bool:
        """Delete one or more SMS messages by index."""
        self.ensure_auth()
        if isinstance(indices, (str, int)):
            indices = [str(indices)]
        for idx in indices:
            req_xml = f'<?xml version="1.0" encoding="UTF-8"?><request><Index>{idx}</Index></request>'
            self.post("/api/sms/delete-sms", req_xml)
        return True

    def ussd_send(self, code: str, timeout: int = 15) -> str:
        """Send USSD code and poll for carrier response."""
        self.ensure_auth()
        ussd_xml = f'<?xml version="1.0" encoding="UTF-8"?><request><content>{code}</content><codeType>CodeTypeRequest</codeType><timeout></timeout></request>'
        self.post("/api/ussd/send", ussd_xml)
        
        for _ in range(timeout):
            time.sleep(1)
            res_get = self.get("/api/ussd/get")
            if "response" in res_get and "content" in res_get["response"]:
                raw_text = res_get["response"]["content"] or ""
                return html.unescape(raw_text)
            if "error" in res_get:
                code_err = str(res_get["error"].get("code", ""))
                # 111019 means USSD in progress, keep polling
                if code_err != "111019":
                    raise GloError(f"USSD error code {code_err}")
                    
        raise GloError("USSD timed out waiting for carrier response")
