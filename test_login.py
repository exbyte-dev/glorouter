import httpx
import xmltodict
import base64
import hashlib
import binascii

def b64_sha256(data: str) -> str:
    h = hashlib.sha256(data.encode('utf-8')).hexdigest()
    return base64.b64encode(h.encode('utf-8')).decode('utf-8')

def test():
    router_url = "http://192.168.8.1"
    password = "Exbyte0101"

    with httpx.Client(base_url=router_url) as client:
        # Get session and token
        res = client.get("/api/webserver/SesTokInfo")
        print("SesTokInfo:", res.text)
        data = xmltodict.parse(res.text)
        
        session = data["response"]["SesInfo"]
        token = data["response"]["TokInfo"]

        print(f"Session: {session}")
        print(f"Token: {token}")

        # Update client session and headers
        client.cookies.set("SessionID", session)
        client.headers.update({"__RequestVerificationToken": token})

        # Check state-login
        res = client.get("/api/user/state-login")
        print("state-login:", res.text)
        state_data = xmltodict.parse(res.text)
        
        # If State == 0, we are logged in, 1 = logged out
        if state_data.get("response", {}).get("State") == "0":
            print("Already logged in.")
        else:
            print("Logging in...")
            # Usually password hash for Huawei HiLink is:
            # step1 = base64(sha256(password))
            # step2 = base64(sha256(step1 + token)) ... wait, it's actually:
            # base64(sha256(username + base64(sha256(password)) + token)) -- wait, let's try just the standard:
            step1 = base64.b64encode(hashlib.sha256(password.encode()).hexdigest().encode()).decode()
            step2 = base64.b64encode(hashlib.sha256(("admin" + step1 + token).encode()).hexdigest().encode()).decode()

            req_xml = f"""<?xml version="1.0" encoding="UTF-8"?>
<request>
<Username>admin</Username>
<Password>{step2}</Password>
<password_type>4</password_type>
</request>"""
            
            res = client.post("/api/user/login", data=req_xml)
            print("login response:", res.text)

if __name__ == "__main__":
    test()
