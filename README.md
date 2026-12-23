<p align="center"><img src="screens/imsafe-icon.svg" width="96" height="96" alt="ImSafe icon"></p>

<h1 align="center">ImSafe</h1>

<p align="center"><b>A personal safety app that walks you home.</b><br>A free Android app. No adverts, no tracking.</p>

<p align="center"><a href="https://torusapps.com/imsafe/"><b>Download ImSafe APK</b></a> &nbsp;·&nbsp; <a href="https://torusapps.com/apps/">All Torus apps</a> &nbsp;·&nbsp; <a href="https://torusapps.com/imsafe/privacy/">Privacy policy</a></p>

<p align="center"><img src="screens/imsafe-1.webp" width="220" alt="ImSafe screen 1"> <img src="screens/imsafe-2.webp" width="220" alt="ImSafe screen 2"> <img src="screens/imsafe-3.webp" width="220" alt="ImSafe screen 3"></p>

## Open source

ImSafe is free and open source under the [GNU GPL version 3](LICENSE), with the additional terms in [NOTICE](NOTICE). Anyone can read the code, check what it does and build it themselves.

- **Source code:** the [`ImSafe/`](ImSafe/) folder.
- **How it is secured:** [SECURITY.md](SECURITY.md) explains what it protects against and how.
- **Every release is checked:** the [Verify release](../../actions/workflows/verify.yml) workflow builds ImSafe from this code and confirms the published APK matches it file for file (apart from its signature).
- **Forks are welcome,** but they must keep the credit "Based on ImSafe by Jonathan Jackson – torusapps.com" in their About screen, use their own name and icon, and stay under GPL-3.0.
- **Questions and ideas:** [Torus Apps community](https://github.com/CustomGPTer/torus-community/discussions).

### Build it yourself

JDK 21 and the Android SDK:

```
cd ImSafe
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleRelease
python3 ../.github/verify_apk.py ImSafe.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Without the signing files the build is left unsigned. The last line compares your build with an APK downloaded from torusapps.com or the Releases page.

## About ImSafe

ImSafe texts your chosen contacts your location in one press, and walks you home with a timer that texts and rings them if you don't arrive. Danger PIN, panic triggers, siren and fake call included. No account, no tracking.

### In one press

- **Photo and location:** The camera opens already finding where you are. Take the picture and your contacts get a text with a map link straight away.
- **Taxi:** Snap the number plate before you get in. ImSafe can read the plate on the phone and put it in the text.
- **Photo links:** Connect your own Google Drive and the photo follows as a link that opens on any phone.
- **Hold for help:** Hold the button for two seconds and your contacts are alerted at once.

### Walk me home

- **A timer that gets help:** Pick a saved place, search a postcode, or just set a time. Arrive and it ends by itself.
- **“Are you OK?”:** When time runs out, an alarm and a full-screen check, even with the phone locked. Enter your PIN to say you're fine.
- **Texts, then calls:** No answer and your contacts get your location, then ImSafe rings them one by one on speaker, with updates every few minutes.
- **Danger PIN:** If you're made to cancel, a second PIN looks exactly like a normal cancel but quietly asks for help.

### When it matters

- **Panic triggers:** Shake the phone hard, or press the side button five times so the screen goes on and off, to raise the alarm without looking. Each is off until you switch it on.
- **Siren:** A loud alarm with a flashing torch and screen, at full volume even on silent.
- **Fake call:** Your phone rings from “Mum”, or whoever you choose, when you need a reason to go.
- **Battery and switch-off:** If the battery gets low or the phone is turned off during a walk, your contacts get your last location.

### Made for you

- **Lone working:** Tucked away in Advanced: check-ins every 15 minutes to 2 hours, with optional fall detection.
- **Widgets and a tile:** Photo, Walk and a 4×2 dashboard with a live countdown, plus a quick settings tile.
- **Test mode:** Practise everything for an hour without texting or ringing anyone.
- **Your words:** See and change every text your contacts get, with a live preview.

## Download the ImSafe APK

- **Official download:** [torusapps.com/imsafe](https://torusapps.com/imsafe/), with the app's screens, release notes and privacy X-ray.
- **From GitHub:** the APK is attached to each release on the [Releases page](https://github.com/CustomGPTer/imsafe/releases).
- **Needs:** Android 10 or later. **Works on:** phones, tablets, foldables.
- **Updates:** the free [Torus Apps](https://torusapps.com/torusapps/) app installs every Torus app and keeps them up to date.

## Privacy

| Adverts | Trackers | Internet access |
| :---: | :---: | :---: |
| None | None | Yes |

Full details: [privacy policy](https://torusapps.com/imsafe/privacy/) and [terms of use](https://torusapps.com/imsafe/terms/).

---

ImSafe is developed by Jonathan Jackson and is one of the free Android apps at [Torus Apps](https://torusapps.com/), all with no adverts and no tracking. Questions: [hello@torusapps.com](mailto:hello@torusapps.com).

If it's useful to you, you can [buy me a coffee](https://torusapps.com/coffee?from=github). Even one helps, and nothing is ever locked.
