# The Huawei HiLink B311-221 Protocol

Everything `glorouter` knows about the Huawei HiLink B311-221 REST API. Derived from the device's own served JavaScript (`/lib/emui-jquery.js`, `/js/public.js`, `/js/index.js`), packet capture via browser devtools, and verified against a live CPE router.

This document serves as the reverse-engineering reference for porting `glorouter` or debugging behavior on similar Huawei HiLink hardware.

---

## Target Device Profile

- **Device:** Huawei LTE CPE B311-221 (`HUAWEI 4G Router 2`)
- **Firmware:** Glo Nigeria build (`WL5B311M_A`)
- **Default Gateway:** `192.168.8.1`
- **Default Admin:** `admin`

---

## 1. Authentication Scheme: SCRAM-SHA256

Unlike legacy Huawei routers which used simple MD5 or double-SHA256 (`/api/user/login`), the B311-221 firmware enforces **SCRAM-SHA256** (Salted Challenge Response Authentication Mechanism) across two handshake endpoints:

1. `/api/user/challenge_login`
2. `/api/user/authentication_login`

### Step 1: Session & Token Handshake
Every request sequence begins with fetching session identifiers:
```http
GET /api/webserver/SesTokInfo
```
Response:
```xml
<response>
  <SesInfo>XzMNQSNHmiPbMmaa3Q2fLMY...</SesInfo>
  <TokInfo>tok1#tok2#tok3#...</TokInfo>
</response>
```
- Set HTTP Cookie: `SessionID=<SesInfo>`
- Set Verification Token: `__RequestVerificationToken: <first token from TokInfo>`

### Step 2: Challenge Request
Send a random 16-byte hex client nonce:
```http
POST /api/user/challenge_login
Cookie: SessionID=<SesInfo>
__RequestVerificationToken: <token>

<request>
  <username>admin</username>
  <firstnonce>3a4f89b2c17e0d44e59128f0a3c7b6e1</firstnonce>
  <mode>1</mode>
</request>
```
Response:
```xml
<response>
  <salt>dc3bd028c18a7ba26ad3086bc4bb0c7e3406a8141f32d57044a3f7234f1ccd9e</salt>
  <iterations>1000</iterations>
  <servernonce>3fa2c97bbdf2908fd95221fcd67d9812NkczZpTNouzlbR5Lmc7kshKhrNta8VHN</servernonce>
</response>
```

### Step 3: Cryptographic Proof Computation
> [!IMPORTANT]
> **The Reverse HMAC Trap:** In RFC 5802 standard SCRAM, `ClientKey = HMAC(SaltedPassword, "Client Key")` where `SaltedPassword` is the HMAC key. In Huawei's JavaScript implementation (`CryptoJS.HmacSHA256(message, key)`), the developers passed `saltPwd` as the message and `"Client Key"` as the key. In Python's `hmac.new(key, msg)`, you must pass `b"Client Key"` as the key and `spwd` as the message!

```python
auth_msg = f"{first_nonce},{server_nonce},{server_nonce}"
salt_bytes = bytes.fromhex(salt)

# 1. PBKDF2
spwd = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt_bytes, iterations, dklen=32)

# 2. Client Key (Reversed HMAC key/msg order)
ckey = hmac.new(b"Client Key", spwd, hashlib.sha256).digest()

# 3. Stored Key
skey = hashlib.sha256(ckey).digest()

# 4. Client Signature
csig = hmac.new(auth_msg.encode("utf-8"), skey, hashlib.sha256).digest()

# 5. Client Proof
cproof = bytes(a ^ b for a, b in zip(ckey, csig)).hex()
```

### Step 4: Authentication Login
```http
POST /api/user/authentication_login
Cookie: SessionID=<SesInfo>
__RequestVerificationToken: <next_token>

<request>
  <clientproof>4eb6ef02bcb5e5101a9e3d1f00c17bddd21...</clientproof>
  <finalnonce>3fa2c97bbdf2908fd95221fcd67d9812NkczZpTNouzlbR5Lmc7kshKhrNta8VHN</finalnonce>
</request>
```
Response:
```xml
<response>
  <serversignature>...</serversignature>
  <rsapubkeysignature>...</rsapubkeysignature>
  <rsae>010001</rsae>
  <rsan>...</rsan>
</response>
```
Upon success, the session is authenticated as admin.

---

## 2. Verification Token Queue Management

Huawei HiLink routers protect against CSRF and replay attacks using sequential tokens:
- Initial `TokInfo` returns up to **32 tokens** separated by `#`.
- For every HTTP request sent, **pop one token** from the front of the queue and send as `__RequestVerificationToken: <token>`.
- In responses, the router sends `__requestverificationtokenone` and `__requestverificationtokentwo` headers with new tokens. Append them to your queue.
- Sending a stale token or the entire `#`-separated string results in error `125003` (`ERROR_WRONG_SESSION_TOKEN`).

---

## 3. Concurrency Lockout (`108005`)

The Huawei B311-221 strictly allows **only one active admin session at a time**.
- If a browser window is logged into `http://192.168.8.1`, `challenge_login` returns `108005: ERROR_LOGIN_TOOMANY_LOGIN`.
- The CLI and dashboard resolve this by caching the active session (`SessionID` and `tokens`) in `~/.local/state/glorouter/session.json`.
- When logging in via CLI or Web UI, close any existing browser tab on `192.168.8.1` to release the router session.

---

## 4. Network Mode & Bearer Preference

Configured network modes are read and written via `/api/net/net-mode`:

| Mode Alias | Router Value (`NetworkMode`) | Meaning |
|---|---|---|
| `auto` | `00` | Automatic (4G / 3G / 2G) |
| `lte` / `4g` | `03` | 4G LTE Only |
| `4g3g` | `0302` | 4G preferred, fallback to 3G |
| `wcdma` / `3g` | `02` | 3G (WCDMA) Only |
| `gsm` / `2g` | `01` | 2G (GSM) Only |

### Read Mode:
```http
GET /api/net/net-mode
```
Response:
```xml
<response>
  <NetworkMode>00</NetworkMode>
  <NetworkBand>2000000680380</NetworkBand>
  <LTEBand>20000800C5</LTEBand>
</response>
```

### Write Mode:
When changing `NetworkMode`, the existing `NetworkBand` and `LTEBand` values must be preserved:
```http
POST /api/net/net-mode

<request>
  <NetworkMode>03</NetworkMode>
  <NetworkBand>2000000680380</NetworkBand>
  <LTEBand>20000800C5</LTEBand>
</request>
```
Response: `<response>OK</response>`.

---

## 5. Asynchronous USSD Suite

In GSM/LTE networks, USSD is an asynchronous dialogue between the CPE and the mobile carrier.

### 1. Initiate Code:
```http
POST /api/ussd/send

<request>
  <content>*310#</content>
  <codeType>CodeTypeRequest</codeType>
  <timeout></timeout>
</request>
```
Response: `<response>OK</response>` (signaling the modem submitted the request).

### 2. Poll for Network Carrier Response:
Immediately query `/api/ussd/get`:
```http
GET /api/ussd/get
```
- While carrier is processing: returns `<error><code>111019</code></error>` (*USSD In Progress*).
- When carrier responds: returns:
```xml
<response>
  <content>TALKMASTA Main: Airtime: N0.00. Rates: 6 mins@30k/sec...</content>
</response>
```
`glorouter` polls `GET /api/ussd/get` once per second up to 15s until `<content>` is delivered.

---

## 6. SMS Inbox & Storage

### 1. Read SMS Count:
```http
GET /api/sms/sms-count
```
Returns `<LocalInbox>`, `<LocalUnread>`, `<LocalMax>`.

### 2. Read Inbox Messages:
```http
POST /api/sms/sms-list

<request>
  <PageIndex>1</PageIndex>
  <ReadCount>20</ReadCount>
  <BoxType>1</BoxType>
  <SortType>0</SortType>
  <Ascending>0</Ascending>
  <UnreadPreferred>0</UnreadPreferred>
</request>
```
Returns `<Messages><Message><Index>...</Index><Phone>...</Phone><Content>...</Content><Date>...</Date><Smstat>0</Smstat></Message></Messages>`.

### 3. Delete Messages:
```http
POST /api/sms/delete-sms

<request>
  <Index>40041</Index>
</request>
```

---

## 7. Error Code Reference

| Code | Name | Meaning / Solution |
|---|---|---|
| `100003` | `ERROR_SYSTEM_NO_RIGHTS` | Endpoint requires admin authentication. Run `glorouter login` or verify password. |
| `100005` | `ERROR_SYSTEM_FORMAT_ERROR` | Malformed XML payload or missing required tag. |
| `108003` | `ERROR_LOGIN_ALREADY_LOGIN` | Repeated login on same session. |
| `108005` | `ERROR_LOGIN_TOOMANY_LOGIN` | Another admin session is active on the router (e.g. browser tab). Close the browser tab. |
| `108006` | `ERROR_LOGIN_USERNAME_PWD_WRONG` | Invalid username or password proof. |
| `111019` | `ERROR_USSD_IN_PROGRESS` | Modem is waiting for the cellular network's USSD answer. Continue polling `/api/ussd/get`. |
| `125001` | `ERROR_WRONG_TOKEN` | CSRF token rejected. Refresh tokens. |
| `125002` | `ERROR_WRONG_SESSION` | Session expired. Re-authenticate with SCRAM. |
| `125003` | `ERROR_WRONG_SESSION_TOKEN` | Token mismatch. Pop from the token queue and update from response headers. |
