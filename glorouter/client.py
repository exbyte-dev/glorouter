import os
import json
import httpx
import xmltodict
import base64
import hashlib
from dotenv import load_dotenv

class GloError(Exception):
    pass

class LoginError(GloError):
    pass

class GloClient:
    def __init__(self, host="192.168.8.1", username="admin", password=None):
        load_dotenv()
        if host.startswith("http://") or host.startswith("https://"):
            self.base_url = host.rstrip("/")
            self.host = host.split("://", 1)[1].rstrip("/")
        else:
            self.host = host.rstrip("/")
            self.base_url = f"http://{self.host}"
        
        self._client = httpx.Client(base_url=self.base_url)
        self.session_id = None
        self.token = None

    def _refresh_tokens(self):
        res = self._client.get("/api/webserver/SesTokInfo")
        if res.status_code != 200:
            raise GloError(f"Failed to fetch SesTokInfo: HTTP {res.status_code}")
        
        data = xmltodict.parse(res.text).get("response", {})
        if "SesInfo" in data and "TokInfo" in data:
            self.session_id = data["SesInfo"]
            self.token = data["TokInfo"]
            self._client.cookies.set("SessionID", self.session_id)
            self._client.headers.update({"__RequestVerificationToken": self.token})
        else:
            raise GloError("SesTokInfo response missing SesInfo or TokInfo.")

    def _update_tokens_from_response(self, res: httpx.Response):
        # Huawei sometimes returns new tokens in headers after a POST
        if "__requestverificationtokenone" in res.headers:
            self.token = res.headers["__requestverificationtokenone"]
            self._client.headers.update({"__RequestVerificationToken": self.token})
        elif "__requestverificationtoken" in res.headers:
            self.token = res.headers["__requestverificationtoken"]
            self._client.headers.update({"__RequestVerificationToken": self.token})
            
        if "SessionID" in res.cookies:
            self.session_id = res.cookies["SessionID"]

    def login(self):
        self._refresh_tokens()
        
        # Check if already logged in
        res = self._client.get("/api/user/state-login")
        state_data = xmltodict.parse(res.text).get("response", {})
        if state_data.get("State") == "0":
            return # Already logged in
            
        if not self.password:
            raise LoginError("Password not provided and not found in .env")

        step1 = base64.b64encode(hashlib.sha256(self.password.encode()).hexdigest().encode()).decode()
        step2 = base64.b64encode(hashlib.sha256((self.username + step1 + self.token).encode()).hexdigest().encode()).decode()

        req_xml = f"""<?xml version="1.0" encoding="UTF-8"?>
<request>
<Username>{self.username}</Username>
<Password>{step2}</Password>
<password_type>4</password_type>
</request>"""

        login_res = self._client.post("/api/user/login", data=req_xml)
        self._update_tokens_from_response(login_res)
        
        try:
            resp_data = xmltodict.parse(login_res.text)
            if resp_data.get("response") == "OK":
                return
            elif "error" in resp_data:
                code = resp_data["error"].get("code")
                if code == "108003":
                    return # 108003 means Already logged in
                raise LoginError(f"Login failed: Code {code}")
        except Exception as e:
            raise LoginError(f"Failed to parse login response: {e}")

    def _parse_response(self, text: str) -> dict:
        text = text.strip()
        if not text:
            return {}
        if text.startswith("{") or text.startswith("["):
            try:
                return json.loads(text)
            except Exception:
                pass
        try:
            return xmltodict.parse(text)
        except Exception:
            return {"raw": text}

    def get(self, endpoint: str) -> dict:
        if not self.session_id or not self.token:
            self._refresh_tokens()
            
        res = self._client.get(endpoint)
        data = self._parse_response(res.text)
        
        # If token expired or session invalid, refresh tokens and retry
        if isinstance(data, dict) and "error" in data:
            code = str(data["error"].get("code", ""))
            if code in ("125002", "125003", "100003"):
                try:
                    self._refresh_tokens()
                    res = self._client.get(endpoint)
                    data = self._parse_response(res.text)
                except Exception:
                    pass
            
        self._update_tokens_from_response(res)
        return data

    def post(self, endpoint: str, data: dict) -> dict:
        if not self.session_id or not self.token:
            self._refresh_tokens()
            
        req_xml = xmltodict.unparse({"request": data}, full_document=False)
        req_xml = f'<?xml version="1.0" encoding="UTF-8"?>\n{req_xml}'
        
        res = self._client.post(endpoint, data=req_xml)
        parsed = self._parse_response(res.text)
        
        # Handle expired token/session
        if isinstance(parsed, dict) and "error" in parsed:
            code = str(parsed["error"].get("code", ""))
            if code in ("125002", "125003"):
                try:
                    self._refresh_tokens()
                    res = self._client.post(endpoint, data=req_xml)
                    parsed = self._parse_response(res.text)
                except Exception:
                    pass
            
        self._update_tokens_from_response(res)
        return parsed

    def get_device_info(self) -> dict:
        """Fetch device information from system/deviceinfo or device/basic_information."""
        try:
            res = self.get("/api/system/deviceinfo")
            if "DeviceName" in res:
                return {
                    "DeviceName": res.get("DeviceName", "B311-221"),
                    "Model": res.get("custinfo", {}).get("CustENFriendlyName") or res.get("FriendlyName", "HUAWEI 4G Router 2"),
                    "HardwareVersion": res.get("HardwareVersion", "N/A"),
                    "SoftwareVersion": res.get("SoftwareVersion", "N/A"),
                    "SerialNumber": res.get("SerialNumber", "N/A"),
                    "UpTime": res.get("UpTime", 0),
                }
        except Exception:
            pass

        # Fallback to basic_information
        basic = self.get("/api/device/basic_information").get("response", {})
        return {
            "DeviceName": basic.get("devicename", "B311-221"),
            "Model": basic.get("spreadname_en", "HUAWEI 4G Router 2"),
            "HardwareVersion": "N/A",
            "SoftwareVersion": "N/A",
            "SerialNumber": "N/A",
            "UpTime": 0,
        }

    def get_monitoring_status(self) -> dict:
        """Fetch connection, signal, and Wi-Fi client status."""
        return self.get("/api/monitoring/status").get("response", {})

    def get_traffic_statistics(self) -> dict:
        """Fetch current and total traffic statistics."""
        return self.get("/api/monitoring/traffic-statistics").get("response", {})

    def get_month_statistics(self) -> dict:
        """Fetch monthly traffic statistics."""
        return self.get("/api/monitoring/month_statistics").get("response", {})

    def get_net_plmn(self) -> dict:
        """Fetch cellular provider info (PLMN)."""
        return self.get("/api/net/current-plmn").get("response", {})

    def get_mobile_dataswitch(self) -> bool:
        """Check if mobile data is enabled."""
        res = self.get("/api/dialup/mobile-dataswitch")
        val = res.get("response", {}).get("dataswitch", "0")
        return str(val) == "1"

    def set_mobile_dataswitch(self, enabled: bool) -> dict:
        """Turn mobile cellular data on or off."""
        payload = {"dataswitch": "1" if enabled else "0"}
        return self.post("/api/dialup/mobile-dataswitch", payload)

    def get_sms_count(self) -> dict:
        """Fetch SMS counts (unread, inbox, max)."""
        return self.get("/api/sms/sms-count").get("response", {})

    def send_sms(self, phone: str, content: str) -> dict:
        """Send an SMS via the router."""
        import datetime
        now = datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        req_data = {
            "Index": -1,
            "Phones": {"Phone": phone},
            "Sca": "",
            "Content": content,
            "Length": len(content),
            "Reserved": 1,
            "Date": now
        }
        return self.post("/api/sms/send-sms", req_data)

