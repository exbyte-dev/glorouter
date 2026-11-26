# Glo Router (Android)

An Android companion app for the **Huawei B311-221** ("HUAWEI 4G Router 2",
Glo Nigeria firmware), the router the `glorouter` CLI and dashboard in the
parent directory talk to. It ports `glorouter/client.py` — the SCRAM-SHA256
login, the token queue and the HiLink endpoints — and the dashboard's features
onto the app shell of [Router Signal](https://github.com/exbyte-dev/zlt-android).

> **Disclaimer:** independent and reverse-engineered. Not affiliated with,
> endorsed by, or supported by Huawei, Glo, or any carrier. The API is
> undocumented and a firmware update can break it.

## What it does

Four tabs, as in the web dashboard, with the signal pinned above the other three:

- **Signal** — the router's 0-5 bars as a meter, upgraded to RSRP once signed
  in; internet state, network type and operator; the network mode switch
  (Auto, 4G, 4G/3G, 3G, 2G); the **mobile data on/off switch**; live and
  monthly **data usage**; a 15-minute walk-test graph; every reading
- **Messages** — inbox and sent items, unread badge, read/reply/mark/delete,
  multi-select, compose with an SMS part counter
- **USSD** — dial codes, answer menus, end the session, saved one-tap codes
- **Speed** — download, upload and ping against `speed.cloudflare.com`, only
  when you press Run

## Protocol notes

The reference is [`../docs/protocol.md`](../docs/protocol.md). The port lives
in `app/src/main/kotlin/dev/glo/companion/net/`:

- `HiLinkAuth` — the client proof, with Huawei's swapped HMAC key/message
  order. PBKDF2 is written out over HMAC with explicit UTF-8 rather than taken
  from `SecretKeyFactory`, whose char-to-byte handling varies by provider.
  `HiLinkAuthTest` pins it against a vector generated from the Python.
- `HiLinkClient` — the `SessionID` cookie and single-use token queue, refilled
  from `SesTokInfo` and topped up from response headers; one re-login and retry
  on `100003`/`12500x`.
- **Lockout safety, beyond the Python:** a password the router refuses
  (`108001/2/6/7`) is never retried by the same client, because the app polls
  and the account locks after repeated failures. Saving credentials builds a
  new client. `108005` (someone else signed in, e.g. a browser tab) backs off
  for 30 seconds and says so on screen.

Departures from `glorouter`, worth verifying on a live router:

- **Send SMS** uses the standard HiLink shape `<Phones><Phone>…</Phone></Phones>`
  rather than glorouter's flat `<Phones>…</Phones>`.
- **`/api/device/signal`** (RSRP/RSRQ/SINR/band), **`/api/sms/set-read`**, the
  sent box (`BoxType 2`) and **`/api/ussd/release`** are standard HiLink
  endpoints glorouter does not call. All are best-effort: if one fails the rest
  of the screen still works (bars, mode, messages).
- HiLink does not say whether a USSD reply wants an answer, so a menu is
  guessed from two or more numbered lines. A wrong guess only changes whether
  the reply box is offered first; you can always send another code.

## Building

Needs JDK 17+ and an Android SDK with `platforms;android-36` and
`build-tools;36.0.0`; put `sdk.dir` in `local.properties`.

```sh
./gradlew testDebugUnitTest    # 59 JVM unit tests, no device needed
./gradlew assembleDebug        # installable, debug-signed APK
./gradlew assembleRelease      # release APK, signed if keystore.properties exists
```

### A hand-off build that opens already connected

For giving the app to someone who should not have to type anything:

```sh
./gradlew assembleDebug -Pzlt.presetPassword='<router password>' [-Pzlt.presetHost=192.168.8.1]
```

The preset is used until something is saved in Settings. **Never commit a
value, and only give such an APK to the person it is for** — the password is
readable by anyone holding the file.

## Network behaviour and privacy

The app talks to the router and, only when the speed test is run, to
`speed.cloudflare.com` over HTTPS. No analytics, crash reporting or telemetry;
`INTERNET` is the only permission. Cleartext is permitted only to an enumerated
list of private gateway addresses (`tools/gen_network_security_config.py`),
and the password is sealed with an Android Keystore key. Demo mode makes no
network connections at all. See [`docs/privacy-policy.md`](docs/privacy-policy.md).
