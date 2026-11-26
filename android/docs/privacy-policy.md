# Privacy Policy — Glo Router

_Last updated: 26 November 2026_

Glo Router is an app for viewing and changing settings on your own 4G router.

## What is collected

Nothing. The app has no analytics, no crash reporting and no telemetry. No
account is required and none can be created. No personal data is collected,
transmitted, sold or shared with anyone, including the developer.

## What is stored on your device

- The address of your router.
- The username for your router, if you changed it from the default.
- The password for your router.
- How often you would like readings refreshed, and your light or dark theme
  choice.
- Any USSD codes you save as shortcuts, with the labels you give them.

Text messages shown in the app are read from your router's SIM card each time
you open the Messages tab. They are not copied into the app's storage. The app
has no access to your phone's own text messages.

The password is encrypted with an AES-GCM key generated in the Android Keystore,
so what is written to storage is meaningless off your device. These settings are
excluded from Android backups for the same reason. All of it is deleted when you
uninstall the app.

## Network access

The app connects to the router at the address you enter, over your local
network. It cannot be pointed at a public address — addresses outside the
private ranges are rejected.

The one exception is the speed test. Only when you press **Run test**, the app
downloads and uploads blank data to and from Cloudflare's public speed-test
service (`speed.cloudflare.com`) over HTTPS and times the transfers. Nothing
about you or your router is sent. Like any website, that service sees your
internet connection's IP address; see Cloudflare's own privacy policy. The app
contacts no server belonging to the developer.

Demo mode makes no network connections at all, the speed test included; its
readings and results are generated inside the app.

## Permissions

`INTERNET` is the only permission the app declares. It is used to reach your
router on your local network and, when you run it, the speed test.

## Children

The app is a network utility with no user-generated content and no social
features. It is not directed at children.

## Contact

ismailaabubakar112@gmail.com

## Affiliation

Glo Router is an independent app. It is not affiliated with, endorsed by, or
supported by Huawei, Glo, or any carrier or manufacturer. It works with hardware it
was reverse-engineered against; it may stop working after a firmware update.
