# ImSafe security

This page explains how ImSafe protects you and your information, in plain terms, with pointers to the code so anyone can check it.

## What ImSafe does

ImSafe tells the people you choose where you are when you need help: a photo and map link in one press, a walk-home timer that alerts them if you don't check in, panic triggers, a siren and a fake call.

## What goes where

- **Alerts go by text message and phone call** straight from your phone to your contacts. There is no ImSafe server in between.
- **Photo links (optional).** If you connect your own Google Drive, a photo is uploaded to your Drive and shared as a link. Nothing is uploaded unless you set this up (`drive/`).
- **Number plates are read on the phone** with Google ML Kit text recognition.
- **Maps** use OpenStreetMap tiles (osmdroid). Postcode and place searches go to postcodes.io and OpenStreetMap Nominatim (`walk/Geocode.kt`).
- **The update check** reads torusapps.com's app list and checks its Ed25519 signature before trusting it (`TorusLinks.kt`).

## Protections

- A PIN cancels an alert, and a separate **danger PIN** looks like a normal cancel but still asks for help.
- **Test mode** lets you practise without texting or ringing anyone.
- An optional fingerprint or PIN lock guards the app, and Android backup is switched off.

## Permissions

Location (to share where you are), text messages and calls (to alert your contacts), camera (photos and plates), notifications and full-screen alerts (the "Are you OK?" check), exact alarms and starting after a restart (timers), internet (optional Drive upload, maps and the update check), and fingerprint (optional). No adverts, trackers or analytics.

## Check the APK matches this code

Every release is checked automatically: the **Verify release** workflow builds ImSafe from this source and compares every file inside the published APK with its own build. The only files allowed to differ are the signature files, which only the original signing key can make, and Android's start-up speed hints in `assets/dexopt/`, which the build tools write slightly differently on each machine. You can run the same check yourself with `.github/verify_apk.py`.

## Reporting a problem

If you find a security problem, please email **hello@torusapps.com** with "ImSafe security" in the subject, rather than opening a public issue. Reports are read by the developer, and confirmed issues are fixed and credited (with your permission) on torusapps.com.
